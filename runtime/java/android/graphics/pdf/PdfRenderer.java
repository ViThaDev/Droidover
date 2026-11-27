package android.graphics.pdf;

import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.os.ParcelFileDescriptor;
import com.macapk.loader.NativeCocoa;
import java.io.IOException;

/**
 * Android PdfRenderer implementation powered by macOS CoreGraphics (Apple Quartz).
 *
 * Renders PDF documents page-by-page directly into Android Bitmaps with high fidelity,
 * vector font antialiasing, and native color reproduction.
 */
public final class PdfRenderer implements AutoCloseable {

    public static final class Page implements AutoCloseable {
        public static final int RENDER_MODE_FOR_DISPLAY = 1;
        public static final int RENDER_MODE_FOR_PRINT = 2;

        private final PdfRenderer mRenderer;
        private final int mIndex;
        private final int mWidth;
        private final int mHeight;
        private boolean mClosed;

        Page(PdfRenderer renderer, int index, int width, int height) {
            mRenderer = renderer;
            mIndex = index;
            mWidth = width;
            mHeight = height;
        }

        public int getIndex() {
            return mIndex;
        }

        public int getWidth() {
            return mWidth;
        }

        public int getHeight() {
            return mHeight;
        }

        public void render(Bitmap destination, Rect destClip, Matrix transform, int renderMode) {
            throwIfClosed();
            if (destination == null) {
                throw new NullPointerException("Bitmap must not be null");
            }
            if (destination.isRecycled()) {
                throw new IllegalArgumentException("Bitmap is recycled");
            }
            if (destination.getConfig() != Bitmap.Config.ARGB_8888 || !destination.isMutable()) {
                throw new IllegalArgumentException("Destination must be mutable ARGB_8888");
            }
            int destWidth = destination.getWidth();
            int destHeight = destination.getHeight();
            Rect clip = destClip == null ? new Rect(0, 0, destWidth, destHeight) : new Rect(destClip);
            if (clip.left < 0 || clip.top < 0 || clip.right > destWidth || clip.bottom > destHeight
                    || clip.left >= clip.right || clip.top >= clip.bottom) {
                throw new IllegalArgumentException("Invalid destination clip");
            }
            if (renderMode != RENDER_MODE_FOR_DISPLAY && renderMode != RENDER_MODE_FOR_PRINT) {
                throw new IllegalArgumentException("Unsupported render mode");
            }
            Matrix effective = transform == null ? new Matrix() : new Matrix(transform);
            if (!effective.isAffine()) throw new IllegalArgumentException("Transform must be affine");
            if (transform == null) {
                effective.setScale((float) clip.width() / mWidth, (float) clip.height() / mHeight);
                effective.postTranslate(clip.left, clip.top);
            }
            float[] values = new float[9];
            effective.getValues(values);
            for (float value : values) {
                if (!Float.isFinite(value)) throw new IllegalArgumentException("Non-finite transform");
            }
            int[] pixels = new int[Math.multiplyExact(destWidth, destHeight)];
            destination.getPixels(pixels, 0, destWidth, 0, 0, destWidth, destHeight);
            if (!NativeCocoa.renderPdfPage(mRenderer.mDocHandle, mIndex, destWidth, destHeight,
                    pixels, values, clip.left, clip.top, clip.right, clip.bottom, renderMode)) {
                throw new IllegalStateException("PDF rendering failed");
            }
            destination.setPixels(pixels, 0, destWidth, 0, 0, destWidth, destHeight);
        }

        @Override
        public void close() {
            throwIfClosed();
            mClosed = true;
            mRenderer.mCurrentPage = null;
        }

        private void throwIfClosed() {
            if (mClosed) {
                throw new IllegalStateException("Already closed");
            }
        }

        @Override
        protected void finalize() throws Throwable {
            try {
                if (!mClosed) close();
            } finally {
                super.finalize();
            }
        }
    }

    private final ParcelFileDescriptor mInput;
    private long mDocHandle;
    private final int mPageCount;
    private Page mCurrentPage;
    private boolean mClosed;

    public PdfRenderer(ParcelFileDescriptor input) throws IOException {
        if (input == null) {
            throw new NullPointerException("input cannot be null");
        }
        mInput = input;
        int fd = input.getFd();
        mDocHandle = NativeCocoa.openPdfDocument(fd);
        if (mDocHandle == 0) {
            throw new IOException("Failed to open PDF document from file descriptor");
        }
        mPageCount = NativeCocoa.getPdfPageCount(mDocHandle);
    }

    public int getPageCount() {
        throwIfClosed();
        return mPageCount;
    }

    public Page openPage(int index) {
        throwIfClosed();
        throwIfPageNotInDocument(index);
        throwIfCurrentPageNotClosed();
        int width = NativeCocoa.getPdfPageWidth(mDocHandle, index);
        int height = NativeCocoa.getPdfPageHeight(mDocHandle, index);
        mCurrentPage = new Page(this, index, width, height);
        return mCurrentPage;
    }

    public boolean shouldScaleForPrinting() {
        throwIfClosed();
        return false;
    }

    @Override
    public void close() {
        throwIfClosed();
        throwIfCurrentPageNotClosed();
        if (mDocHandle != 0) {
            NativeCocoa.closePdfDocument(mDocHandle);
            mDocHandle = 0;
        }
        if (mInput != null) {
            mInput.close();
        }
        mClosed = true;
    }

    private void throwIfClosed() {
        if (mClosed) {
            throw new IllegalStateException("Already closed");
        }
    }

    private void throwIfPageNotInDocument(int pageIndex) {
        if (pageIndex < 0 || pageIndex >= mPageCount) {
            throw new IllegalArgumentException("Invalid page index: " + pageIndex + ", page count: " + mPageCount);
        }
    }

    private void throwIfCurrentPageNotClosed() {
        if (mCurrentPage != null) {
            throw new IllegalStateException("Current page not closed");
        }
    }

    @Override
    protected void finalize() throws Throwable {
        try {
            if (!mClosed) close();
        } finally {
            super.finalize();
        }
    }
}
