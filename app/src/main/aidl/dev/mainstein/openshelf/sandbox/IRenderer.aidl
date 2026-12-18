package dev.mainstein.openshelf.sandbox;

import android.graphics.Bitmap;
import android.os.ParcelFileDescriptor;

/** Page documents (PDF, DjVu) decoded in the isolated renderer process. */
interface IRenderer {
    /** Opens the file behind fd ("pdf" or "djvu"); returns a document id, or 0 when it cannot be read. */
    int open(in ParcelFileDescriptor fd, String kind);
    void close(int doc);
    int pageCount(int doc);
    /** Page sizes as width/height pairs, in the document's own units. */
    int[] sizes(int doc);
    /** Renders the whole page at width x height pixels, or returns null. */
    Bitmap render(int doc, int page, int width, int height);
    String text(int doc, int page);
    String[] outlineTitles(int doc);
    /** page/depth pairs matching outlineTitles; page is -1 when an entry has no target. */
    int[] outlineTargets(int doc);
    String meta(int doc, String key);
}
