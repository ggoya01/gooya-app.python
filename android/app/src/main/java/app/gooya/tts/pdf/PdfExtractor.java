package app.gooya.tts.pdf;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * اجرای استخراج متن PDF در پس‌زمینه (همه‌چیز جاوا).
 * منطق استخراج در PdfTextExtractor و ترتیب‌دهی متن فارسی در PdfTextOrder است؛ این کلاس فقط فایل را
 * آماده می‌کند، کار را در یک نخ پس‌زمینه اجرا می‌کند و نتیجه را (در نخ اصلی) گزارش می‌دهد.
 * هیچ وابستگی‌ای به رابط کاربری ندارد.
 */
public final class PdfExtractor {

    private static final String TAG = "PdfExtractor";
    private static final String DIR = "pdf_import";
    private static final Object INIT_LOCK = new Object();
    private static boolean initialized;
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "pdf-extract");
        t.setDaemon(true);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private PdfExtractor() { }

    public enum Status { OK, CANCELLED, ENCRYPTED, NO_TEXT, CORRUPT, MEMORY, ERROR }

    public static final class Result {
        public final Status status;
        /** فقط وقتی status == OK؛ فراخواننده باید پس از خواندن آن را حذف کند */
        public final File textFile;
        public final int pages;
        public final int words;

        Result(Status status, File textFile, int pages, int words) {
            this.status = status;
            this.textFile = textFile;
            this.pages = pages;
            this.words = words;
        }
    }

    /** هر دو متد در نخ اصلی صدا زده می‌شوند و پس از cancel() دیگر هرگز صدا زده نمی‌شوند */
    public interface Listener {
        void onProgress(int done, int total);
        void onResult(Result result);
    }

    public static final class Job implements Runnable {
        private final Context context;
        private final Uri uri;
        private final Listener listener;
        private final AtomicBoolean cancelFlag = new AtomicBoolean(false);
        private volatile boolean detached;

        Job(Context context, Uri uri, Listener listener) {
            this.context = context.getApplicationContext();
            this.uri = uri;
            this.listener = listener;
        }

        /** لغو واقعی: پردازش پس از صفحهٔ جاری متوقف می‌شود و هیچ callbackی بعد از این صدا زده نمی‌شود */
        public void cancel() {
            detached = true;
            cancelFlag.set(true);
        }

        void postProgress(int done, int total) {
            if (detached) return;
            MAIN.post(() -> {
                if (!detached) listener.onProgress(done, total);
            });
        }

        private void postResult(Result r) {
            MAIN.post(() -> {
                if (detached) {
                    if (r.textFile != null) //noinspection ResultOfMethodCallIgnored
                        r.textFile.delete();
                } else {
                    listener.onResult(r);
                }
            });
        }

        @Override
        public void run() {
            File dir = new File(context.getCacheDir(), DIR);
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            File in = null;
            File out = null;
            Result result;
            try {
                in = File.createTempFile("in_", ".pdf", dir);
                out = File.createTempFile("out_", ".txt", dir);
                if (!copyToFile(in)) {
                    result = new Result(Status.CANCELLED, null, 0, 0);
                } else {
                    result = runExtraction(in, out);
                }
            } catch (OutOfMemoryError e) {
                Log.e(TAG, "out of memory", e);
                result = new Result(Status.MEMORY, null, 0, 0);
            } catch (Throwable e) {
                Log.e(TAG, "extraction failed", e);
                result = new Result(Status.ERROR, null, 0, 0);
            } finally {
                if (in != null) //noinspection ResultOfMethodCallIgnored
                    in.delete();
            }
            if (result.status != Status.OK && out != null) //noinspection ResultOfMethodCallIgnored
                out.delete();
            postResult(result);
        }

        /** فایل انتخاب‌شده را جریانی (بدون بارگذاری کامل در حافظه) در حافظهٔ موقت کپی می‌کند */
        private boolean copyToFile(File target) throws IOException {
            try (InputStream is = context.getContentResolver().openInputStream(uri)) {
                if (is == null) throw new IOException("cannot open " + uri);
                try (OutputStream os = new FileOutputStream(target)) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = is.read(buf)) > 0) {
                        if (cancelFlag.get()) return false;
                        os.write(buf, 0, n);
                    }
                }
            }
            return !cancelFlag.get();
        }

        private Result runExtraction(File in, File out) {
            synchronized (INIT_LOCK) {
                if (!initialized) {
                    PDFBoxResourceLoader.init(context); // بارگذاری منابع PDFBox (فهرست نام‌ها، CMapها)
                    initialized = true;
                }
            }
            PdfTextExtractor.Result r = PdfTextExtractor.extract(in, out, cancelFlag, new PdfTextExtractor.Progress() {
                @Override
                public void onPage(int done, int total) {
                    postProgress(done, total);
                }
            });
            if (r.status != PdfTextExtractor.Status.OK) {
                Log.w(TAG, "extract status=" + r.status + " pages=" + r.pages + " msg=" + r.message);
            }
            Status status;
            switch (r.status) {
                case OK: status = Status.OK; break;
                case CANCELLED: status = Status.CANCELLED; break;
                case ENCRYPTED: status = Status.ENCRYPTED; break;
                case NO_TEXT: status = Status.NO_TEXT; break;
                case CORRUPT: status = Status.CORRUPT; break;
                case MEMORY: status = Status.MEMORY; break;
                default: status = Status.ERROR;
            }
            return new Result(status, status == Status.OK ? out : null, r.pages, r.words);
        }
    }

    public static Job start(Context context, Uri uri, Listener listener) {
        Job job = new Job(context, uri, listener);
        EXECUTOR.execute(job);
        return job;
    }
}
