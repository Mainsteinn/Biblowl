Open Shelf 1.0.9 — reader fix

- Fixes the book reader after 1.0.8: the new page security policy also blocked the reader's own styles and scripts. As a result, text size, dark themes, margins, page layout and tap-to-hide controls stopped working in EPUB books. All of them work again.
- The security protections from 1.0.8 stay in place. Book pages still cannot run their own scripts or load anything from the internet.
- A new automated check confirms that the policy is valid, and that the reader's own files still load next to it.

Requires Android 8.0 or later.
