// JNI bridge to PDFium, used only inside the isolated renderer process. Documents are read
// through a file descriptor, so the process never needs to open files by itself.
#include <jni.h>
#include <android/bitmap.h>
#include <sys/stat.h>
#include <unistd.h>
#include <cerrno>
#include <cstring>
#include <mutex>
#include <string>
#include <unordered_set>
#include <vector>
#include "fpdfview.h"
#include "fpdf_doc.h"
#include "fpdf_text.h"

namespace {

std::mutex gLock;  // PDFium is not thread-safe.
bool gInit = false;

struct Doc {
    int fd;
    FPDF_FILEACCESS access;
    FPDF_DOCUMENT doc;
};

constexpr int kMaxDepth = 32;
constexpr size_t kMaxItems = 2048;
constexpr int kMaxText = 1 << 20;

int readBlock(void *param, unsigned long pos, unsigned char *buf, unsigned long size) {
    int fd = static_cast<Doc *>(param)->fd;
    unsigned long done = 0;
    while (done < size) {
        ssize_t n = pread(fd, buf + done, size - done, (off_t) (pos + done));
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) return 0;
        done += (unsigned long) n;
    }
    return 1;
}

void init() {
    if (gInit) return;
    FPDF_LIBRARY_CONFIG config;
    memset(&config, 0, sizeof(config));
    config.version = 2;
    FPDF_InitLibraryWithConfig(&config);
    gInit = true;
}

// PDFium hands out UTF-16LE strings with a terminating NUL, sized in bytes.
jstring utf16(JNIEnv *env, const std::vector<unsigned short> &buf, size_t bytes) {
    size_t n = bytes / 2;
    if (n > buf.size()) n = buf.size();
    while (n > 0 && buf[n - 1] == 0) n--;
    return env->NewString(reinterpret_cast<const jchar *>(buf.data()), (jsize) n);
}

bool validPage(Doc *d, int page) { return page >= 0 && page < FPDF_GetPageCount(d->doc); }

int targetPage(FPDF_DOCUMENT doc, FPDF_BOOKMARK bm) {
    FPDF_DEST dest = FPDFBookmark_GetDest(doc, bm);
    if (!dest) {
        FPDF_ACTION action = FPDFBookmark_GetAction(bm);
        if (action && FPDFAction_GetType(action) == PDFACTION_GOTO) dest = FPDFAction_GetDest(doc, action);
    }
    if (!dest) return -1;
    int page = FPDFDest_GetDestPageIndex(doc, dest);
    return (page >= 0 && page < FPDF_GetPageCount(doc)) ? page : -1;
}

void walk(FPDF_DOCUMENT doc, FPDF_BOOKMARK parent, int depth, std::unordered_set<void *> &seen,
          std::vector<std::vector<unsigned short>> &titles, std::vector<int> &pages, std::vector<int> &depths) {
    if (depth > kMaxDepth) return;
    for (FPDF_BOOKMARK bm = FPDFBookmark_GetFirstChild(doc, parent);
         bm && titles.size() < kMaxItems; bm = FPDFBookmark_GetNextSibling(doc, bm)) {
        // Outlines in a hostile file can loop back on themselves.
        if (!seen.insert(bm).second) return;
        unsigned long len = FPDFBookmark_GetTitle(bm, nullptr, 0);
        std::vector<unsigned short> title(len > 2 && len < (1u << 16) ? len / 2 + 1 : 1, 0);
        if (len > 2 && len < (1u << 16)) FPDFBookmark_GetTitle(bm, title.data(), title.size() * 2);
        titles.push_back(title);
        pages.push_back(targetPage(doc, bm));
        depths.push_back(depth);
        walk(doc, bm, depth + 1, seen, titles, pages, depths);
    }
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_dev_mainstein_openshelf_sandbox_PdfNative_nativeOpen(JNIEnv *, jclass, jint fd) {
    std::lock_guard<std::mutex> g(gLock);
    init();
    struct stat st;
    if (fd < 0 || fstat(fd, &st) != 0 || !S_ISREG(st.st_mode) || st.st_size <= 0) {
        if (fd >= 0) close(fd);
        return 0;
    }
    auto *d = new Doc{fd, {}, nullptr};
    d->access.m_FileLen = (unsigned long) st.st_size;
    d->access.m_GetBlock = readBlock;
    d->access.m_Param = d;
    d->doc = FPDF_LoadCustomDocument(&d->access, nullptr);
    if (!d->doc) {
        close(fd);
        delete d;
        return 0;
    }
    return reinterpret_cast<jlong>(d);
}

JNIEXPORT void JNICALL
Java_dev_mainstein_openshelf_sandbox_PdfNative_nativeClose(JNIEnv *, jclass, jlong handle) {
    std::lock_guard<std::mutex> g(gLock);
    auto *d = reinterpret_cast<Doc *>(handle);
    if (!d) return;
    FPDF_CloseDocument(d->doc);
    close(d->fd);
    delete d;
}

JNIEXPORT jint JNICALL
Java_dev_mainstein_openshelf_sandbox_PdfNative_nativePageCount(JNIEnv *, jclass, jlong handle) {
    std::lock_guard<std::mutex> g(gLock);
    auto *d = reinterpret_cast<Doc *>(handle);
    return d ? FPDF_GetPageCount(d->doc) : 0;
}

// Page sizes in points, as {width, height} pairs.
JNIEXPORT jintArray JNICALL
Java_dev_mainstein_openshelf_sandbox_PdfNative_nativeSizes(JNIEnv *env, jclass, jlong handle) {
    std::lock_guard<std::mutex> g(gLock);
    auto *d = reinterpret_cast<Doc *>(handle);
    int n = d ? FPDF_GetPageCount(d->doc) : 0;
    if (n < 0) n = 0;
    std::vector<jint> out((size_t) n * 2);
    for (int i = 0; i < n; i++) {
        FS_SIZEF size{0, 0};
        if (!FPDF_GetPageSizeByIndexF(d->doc, i, &size) || !(size.width > 0) || !(size.height > 0) ||
            size.width > 1e6f || size.height > 1e6f) {
            size = FS_SIZEF{612, 792};
        }
        out[i * 2] = (jint) (size.width + 0.5f);
        out[i * 2 + 1] = (jint) (size.height + 0.5f);
    }
    jintArray arr = env->NewIntArray((jsize) out.size());
    if (arr && !out.empty()) env->SetIntArrayRegion(arr, 0, (jsize) out.size(), out.data());
    return arr;
}

// Renders the whole page scaled to the bitmap's size.
JNIEXPORT jboolean JNICALL
Java_dev_mainstein_openshelf_sandbox_PdfNative_nativeRender(JNIEnv *env, jclass, jlong handle, jint pageNo, jobject bitmap) {
    std::lock_guard<std::mutex> g(gLock);
    auto *d = reinterpret_cast<Doc *>(handle);
    if (!d || !validPage(d, pageNo)) return JNI_FALSE;
    AndroidBitmapInfo bi;
    if (AndroidBitmap_getInfo(env, bitmap, &bi) < 0 || bi.format != ANDROID_BITMAP_FORMAT_RGBA_8888) return JNI_FALSE;
    FPDF_PAGE page = FPDF_LoadPage(d->doc, pageNo);
    if (!page) return JNI_FALSE;
    void *pixels = nullptr;
    jboolean ok = JNI_FALSE;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) >= 0) {
        FPDF_BITMAP bmp = FPDFBitmap_CreateEx((int) bi.width, (int) bi.height, FPDFBitmap_BGRA, pixels, (int) bi.stride);
        if (bmp) {
            FPDFBitmap_FillRect(bmp, 0, 0, (int) bi.width, (int) bi.height, 0xFFFFFFFF);
            FPDF_RenderPageBitmap(bmp, page, 0, 0, (int) bi.width, (int) bi.height, 0, FPDF_ANNOT | FPDF_REVERSE_BYTE_ORDER);
            FPDFBitmap_Destroy(bmp);
            ok = JNI_TRUE;
        }
        AndroidBitmap_unlockPixels(env, bitmap);
    }
    FPDF_ClosePage(page);
    return ok;
}

JNIEXPORT jstring JNICALL
Java_dev_mainstein_openshelf_sandbox_PdfNative_nativeText(JNIEnv *env, jclass, jlong handle, jint pageNo) {
    std::lock_guard<std::mutex> g(gLock);
    auto *d = reinterpret_cast<Doc *>(handle);
    if (!d || !validPage(d, pageNo)) return env->NewStringUTF("");
    FPDF_PAGE page = FPDF_LoadPage(d->doc, pageNo);
    if (!page) return env->NewStringUTF("");
    FPDF_TEXTPAGE text = FPDFText_LoadPage(page);
    jstring out = nullptr;
    if (text) {
        int n = FPDFText_CountChars(text);
        if (n > kMaxText) n = kMaxText;
        if (n > 0) {
            std::vector<unsigned short> buf((size_t) n + 1, 0);
            int got = FPDFText_GetText(text, 0, n, buf.data());
            out = utf16(env, buf, got > 0 ? (size_t) got * 2 : 0);
        }
        FPDFText_ClosePage(text);
    }
    FPDF_ClosePage(page);
    return out ? out : env->NewStringUTF("");
}

// Outline as titles; `out` receives page/depth pairs (page -1 when the entry has no target).
JNIEXPORT jobjectArray JNICALL
Java_dev_mainstein_openshelf_sandbox_PdfNative_nativeOutline(JNIEnv *env, jclass, jlong handle, jintArray out) {
    std::lock_guard<std::mutex> g(gLock);
    auto *d = reinterpret_cast<Doc *>(handle);
    jclass strClass = env->FindClass("java/lang/String");
    std::vector<std::vector<unsigned short>> titles;
    std::vector<int> pages, depths;
    if (d) {
        std::unordered_set<void *> seen;
        walk(d->doc, nullptr, 0, seen, titles, pages, depths);
    }
    size_t n = titles.size();
    if (env->GetArrayLength(out) >= (jsize) (n * 2)) {
        std::vector<jint> flat;
        for (size_t i = 0; i < n; i++) { flat.push_back(pages[i]); flat.push_back(depths[i]); }
        if (n) env->SetIntArrayRegion(out, 0, (jsize) flat.size(), flat.data());
    }
    jobjectArray arr = env->NewObjectArray((jsize) n, strClass, nullptr);
    for (size_t i = 0; i < n; i++) {
        jstring t = utf16(env, titles[i], titles[i].size() * 2);
        env->SetObjectArrayElement(arr, (jsize) i, t);
        env->DeleteLocalRef(t);
    }
    return arr;
}

JNIEXPORT jstring JNICALL
Java_dev_mainstein_openshelf_sandbox_PdfNative_nativeMeta(JNIEnv *env, jclass, jlong handle, jstring jkey) {
    std::lock_guard<std::mutex> g(gLock);
    auto *d = reinterpret_cast<Doc *>(handle);
    if (!d) return env->NewStringUTF("");
    const char *key = env->GetStringUTFChars(jkey, nullptr);
    std::string k = key ? key : "";
    env->ReleaseStringUTFChars(jkey, key);
    unsigned long len = FPDF_GetMetaText(d->doc, k.c_str(), nullptr, 0);
    if (len <= 2 || len > (1u << 16)) return env->NewStringUTF("");
    std::vector<unsigned short> buf(len / 2 + 1, 0);
    unsigned long got = FPDF_GetMetaText(d->doc, k.c_str(), buf.data(), buf.size() * 2);
    return utf16(env, buf, got);
}

}  // extern "C"
