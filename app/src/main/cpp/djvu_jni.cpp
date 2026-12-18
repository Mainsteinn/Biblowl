// JNI bridge between the app and DjVuLibre's ddjvuapi: open a document, read page sizes and the
// outline, and render a page (or a part of it) straight into an Android bitmap.
#include <jni.h>
#include <android/bitmap.h>
#include <sys/stat.h>
#include <unistd.h>
#include <cerrno>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>
#include "ddjvuapi.h"
#include "miniexp.h"

namespace {

struct Doc {
    ddjvu_context_t *ctx;
    ddjvu_document_t *doc;
};

void drain(ddjvu_context_t *ctx, bool wait) {
    if (wait) ddjvu_message_wait(ctx);
    while (const ddjvu_message_t *m = ddjvu_message_peek(ctx)) {
        // Indirect documents ask for other files; only the single file we were given is ever served.
        if (m->m_any.tag == DDJVU_NEWSTREAM && m->m_newstream.streamid != 0)
            ddjvu_stream_close(m->m_any.document, m->m_newstream.streamid, 1);
        ddjvu_message_pop(ctx);
    }
}

// Upper bound for a document read into the decoder.
constexpr off_t kMaxFile = (off_t) 1 << 30;

bool waitDoc(ddjvu_context_t *ctx, ddjvu_document_t *doc) {
    while (!ddjvu_document_decoding_done(doc)) drain(ctx, true);
    return !ddjvu_document_decoding_error(doc);
}

bool waitPage(ddjvu_context_t *ctx, ddjvu_page_t *page) {
    while (!ddjvu_page_decoding_done(page)) drain(ctx, true);
    return !ddjvu_page_decoding_error(page);
}

// Limits for untrusted outlines: nesting depth and number of entries.
constexpr int kMaxDepth = 32;
constexpr size_t kMaxItems = 2048;

// Builds a Java string from UTF-8 bytes. NewStringUTF aborts the process on malformed input,
// and text inside a book file can be anything.
jstring toJString(JNIEnv *env, const char *s) {
    jsize n = s ? (jsize) strnlen(s, 1 << 24) : 0;
    jbyteArray bytes = env->NewByteArray(n);
    if (!bytes) return nullptr;
    if (n) env->SetByteArrayRegion(bytes, 0, n, reinterpret_cast<const jbyte *>(s));
    jclass str = env->FindClass("java/lang/String");
    jmethodID ctor = env->GetMethodID(str, "<init>", "([BLjava/lang/String;)V");
    jstring charset = env->NewStringUTF("UTF-8");
    auto out = static_cast<jstring>(env->NewObject(str, ctor, bytes, charset));
    env->DeleteLocalRef(bytes);
    env->DeleteLocalRef(charset);
    env->DeleteLocalRef(str);
    return out;
}

bool validPage(ddjvu_document_t *doc, int page) {
    return page >= 0 && page < ddjvu_document_get_pagenum(doc);
}

void flattenOutline(miniexp_t node, int depth, ddjvu_document_t *doc,
                    std::vector<std::string> &titles, std::vector<int> &pages, std::vector<int> &depths) {
    if (depth > kMaxDepth) return;
    for (; miniexp_consp(node) && titles.size() < kMaxItems; node = miniexp_cdr(node)) {
        miniexp_t item = miniexp_car(node);
        if (!miniexp_consp(item) || !miniexp_stringp(miniexp_car(item))) continue;
        const char *title = miniexp_to_str(miniexp_car(item));
        miniexp_t link = miniexp_cadr(item);
        int page = -1;
        if (miniexp_stringp(link)) {
            const char *s = miniexp_to_str(link);
            if (s && s[0] == '#') {
                const char *target = s + 1;
                int n = ddjvu_document_get_filenum(doc);
                for (int i = 0; i < n && page < 0; i++) {
                    ddjvu_fileinfo_t info;
                    // Page ids and titles both work as link targets.
                    if (ddjvu_document_get_fileinfo(doc, i, &info) == DDJVU_JOB_OK && info.type == 'P') {
                        if ((info.id && strcmp(info.id, target) == 0) || (info.title && strcmp(info.title, target) == 0)) page = info.pageno;
                    }
                }
                if (page < 0) page = atoi(target) - 1;
                if (!validPage(doc, page)) page = -1;
            }
        }
        titles.emplace_back(title ? title : "");
        pages.push_back(page);
        depths.push_back(depth);
        flattenOutline(miniexp_cddr(item), depth + 1, doc, titles, pages, depths);
    }
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_dev_mainstein_openshelf_sandbox_DjvuNative_nativeOpen(JNIEnv *, jclass, jint fd) {
    struct stat st;
    if (fd < 0 || fstat(fd, &st) != 0 || !S_ISREG(st.st_mode) || st.st_size <= 0 || st.st_size > kMaxFile) {
        if (fd >= 0) close(fd);
        return 0;
    }
    ddjvu_context_t *ctx = ddjvu_context_create("openshelf");
    ddjvu_cache_set_size(ctx, 32 * 1024 * 1024);
    ddjvu_document_t *doc = ddjvu_document_create(ctx, "file:///book.djvu", 1);
    bool fed = doc != nullptr;
    if (doc) {
        std::vector<char> buf(1 << 20);
        off_t pos = 0;
        while (pos < st.st_size) {
            ssize_t n = pread(fd, buf.data(), buf.size(), pos);
            if (n < 0 && errno == EINTR) continue;
            if (n <= 0) { fed = false; break; }
            ddjvu_stream_write(doc, 0, buf.data(), (unsigned long) n);
            pos += n;
        }
        ddjvu_stream_close(doc, 0, fed ? 0 : 1);
    }
    close(fd);
    if (!doc || !fed || !waitDoc(ctx, doc)) {
        if (doc) ddjvu_document_release(doc);
        ddjvu_context_release(ctx);
        return 0;
    }
    return reinterpret_cast<jlong>(new Doc{ctx, doc});
}

JNIEXPORT void JNICALL
Java_dev_mainstein_openshelf_sandbox_DjvuNative_nativeClose(JNIEnv *, jclass, jlong handle) {
    auto *d = reinterpret_cast<Doc *>(handle);
    if (!d) return;
    ddjvu_document_release(d->doc);
    ddjvu_context_release(d->ctx);
    delete d;
}

JNIEXPORT jint JNICALL
Java_dev_mainstein_openshelf_sandbox_DjvuNative_nativePageCount(JNIEnv *, jclass, jlong handle) {
    auto *d = reinterpret_cast<Doc *>(handle);
    return d ? ddjvu_document_get_pagenum(d->doc) : 0;
}

// Returns {width, height, dpi} or null.
JNIEXPORT jintArray JNICALL
Java_dev_mainstein_openshelf_sandbox_DjvuNative_nativePageInfo(JNIEnv *env, jclass, jlong handle, jint page) {
    auto *d = reinterpret_cast<Doc *>(handle);
    if (!d || !validPage(d->doc, page)) return nullptr;
    ddjvu_pageinfo_t info;
    ddjvu_status_t st;
    while ((st = ddjvu_document_get_pageinfo(d->doc, page, &info)) < DDJVU_JOB_OK) drain(d->ctx, true);
    if (st != DDJVU_JOB_OK) return nullptr;
    jint out[3] = {info.width, info.height, info.dpi};
    jintArray arr = env->NewIntArray(3);
    env->SetIntArrayRegion(arr, 0, 3, out);
    return arr;
}

// Renders the rectangle (x, y, bitmap size) of the page scaled to (fullW, fullH) into the bitmap.
JNIEXPORT jboolean JNICALL
Java_dev_mainstein_openshelf_sandbox_DjvuNative_nativeRender(JNIEnv *env, jclass, jlong handle, jint pageNo,
                                                      jobject bitmap, jint fullW, jint fullH, jint x, jint y) {
    auto *d = reinterpret_cast<Doc *>(handle);
    if (!d) return JNI_FALSE;
    AndroidBitmapInfo bi;
    if (AndroidBitmap_getInfo(env, bitmap, &bi) < 0 || bi.format != ANDROID_BITMAP_FORMAT_RGBA_8888) return JNI_FALSE;
    if (!validPage(d->doc, pageNo) || fullW <= 0 || fullH <= 0 || fullW > 32768 || fullH > 32768 || x < 0 || y < 0) return JNI_FALSE;
    ddjvu_page_t *page = ddjvu_page_create_by_pageno(d->doc, pageNo);
    if (!page) return JNI_FALSE;
    if (!waitPage(d->ctx, page)) { ddjvu_page_release(page); return JNI_FALSE; }

    unsigned int masks[4] = {0x000000ff, 0x0000ff00, 0x00ff0000, 0xff000000};
    ddjvu_format_t *fmt = ddjvu_format_create(DDJVU_FORMAT_RGBMASK32, 4, masks);
    ddjvu_format_set_row_order(fmt, 1);
    ddjvu_format_set_y_direction(fmt, 1);
    ddjvu_rect_t prect = {0, 0, (unsigned) fullW, (unsigned) fullH};
    ddjvu_rect_t rrect = {x, y, bi.width, bi.height};
    void *pixels = nullptr;
    jboolean ok = JNI_FALSE;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) >= 0) {
        if (ddjvu_page_render(page, DDJVU_RENDER_COLOR, &prect, &rrect, fmt, bi.stride, static_cast<char *>(pixels))) {
            // ddjvu leaves alpha at zero; make every pixel opaque.
            for (uint32_t row = 0; row < bi.height; row++) {
                auto *p = reinterpret_cast<uint32_t *>(static_cast<char *>(pixels) + row * bi.stride);
                for (uint32_t col = 0; col < bi.width; col++) p[col] |= 0xff000000u;
            }
            ok = JNI_TRUE;
        } else {
            memset(pixels, 0xff, bi.stride * bi.height);
        }
        AndroidBitmap_unlockPixels(env, bitmap);
    }
    ddjvu_format_release(fmt);
    ddjvu_page_release(page);
    return ok;
}

// Returns the plain text of a page, or an empty string.
JNIEXPORT jstring JNICALL
Java_dev_mainstein_openshelf_sandbox_DjvuNative_nativePageText(JNIEnv *env, jclass, jlong handle, jint page) {
    auto *d = reinterpret_cast<Doc *>(handle);
    if (!d || !validPage(d->doc, page)) return env->NewStringUTF("");
    miniexp_t r;
    while ((r = ddjvu_document_get_pagetext(d->doc, page, "page")) == miniexp_dummy) drain(d->ctx, true);
    std::string out;
    std::vector<miniexp_t> stack{r};
    while (!stack.empty()) {
        miniexp_t e = stack.back();
        stack.pop_back();
        if (!miniexp_consp(e)) continue;
        // (type x0 y0 x1 y1 child... | "text")
        miniexp_t rest = miniexp_cdr(miniexp_cdr(miniexp_cdr(miniexp_cdr(miniexp_cdr(e)))));
        std::vector<miniexp_t> kids;
        for (; miniexp_consp(rest); rest = miniexp_cdr(rest)) kids.push_back(miniexp_car(rest));
        for (auto it = kids.rbegin(); it != kids.rend(); ++it) {
            if (miniexp_stringp(*it)) { out += miniexp_to_str(*it); out += ' '; }
            else stack.push_back(*it);
        }
    }
    ddjvu_miniexp_release(d->doc, r);
    return toJString(env, out.c_str());
}

// Outline flattened into parallel arrays: titles, then an int array of page/depth pairs.
JNIEXPORT jobjectArray JNICALL
Java_dev_mainstein_openshelf_sandbox_DjvuNative_nativeOutline(JNIEnv *env, jclass, jlong handle, jintArray out) {
    auto *d = reinterpret_cast<Doc *>(handle);
    jclass strClass = env->FindClass("java/lang/String");
    if (!d) return env->NewObjectArray(0, strClass, nullptr);
    miniexp_t r;
    while ((r = ddjvu_document_get_outline(d->doc)) == miniexp_dummy) drain(d->ctx, true);
    std::vector<std::string> titles;
    std::vector<int> pages, depths;
    if (miniexp_consp(r) && miniexp_car(r) == miniexp_symbol("bookmarks"))
        flattenOutline(miniexp_cdr(r), 0, d->doc, titles, pages, depths);
    ddjvu_miniexp_release(d->doc, r);
    size_t n = titles.size();
    if (env->GetArrayLength(out) >= (jsize) (n * 2)) {
        std::vector<jint> flat;
        for (size_t i = 0; i < n; i++) { flat.push_back(pages[i]); flat.push_back(depths[i]); }
        if (n) env->SetIntArrayRegion(out, 0, (jsize) flat.size(), flat.data());
    }
    jobjectArray arr = env->NewObjectArray((jsize) n, strClass, nullptr);
    for (size_t i = 0; i < n; i++) {
        jstring t = toJString(env, titles[i].c_str());
        env->SetObjectArrayElement(arr, (jsize) i, t);
        env->DeleteLocalRef(t);
    }
    return arr;
}

}  // extern "C"
