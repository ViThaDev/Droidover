import android.app.Application;
import android.os.Handler;
import android.os.HandlerThread;
import android.webkit.*;
import java.lang.reflect.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

public final class WebMessageChannelCheck {
    static void expect(Class<? extends Throwable> type, Runnable action) {
        try { action.run(); } catch (Throwable error) {
            if (type.isInstance(error)) return;
            throw new AssertionError(error);
        }
        throw new AssertionError("Expected " + type.getSimpleName());
    }
    static int[] transfer(WebView view, WebMessagePort[] ports) {
        try {
            Method m = WebView.class.getDeclaredMethod("macapkTransferPorts", WebMessagePort[].class);
            m.setAccessible(true);
            return (int[]) m.invoke(view, (Object) ports);
        } catch (InvocationTargetException error) {
            throw (RuntimeException) error.getCause();
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }
    public static void main(String[] args) throws Exception {
        WebView view = new WebView(new Application());
        WebMessagePort[] pair = view.createWebMessageChannel();
        HandlerThread thread = new HandlerThread("message-port-check");
        thread.start();
        try {
            CountDownLatch received = new CountDownLatch(2);
            AtomicReference<Throwable> failure = new AtomicReference<>();
            pair[0].postMessage(new WebMessage("queued"));
            pair[1].setWebMessageCallback(new WebMessagePort.WebMessageCallback() {
                public void onMessage(WebMessagePort port, WebMessage message) {
                    if (Thread.currentThread() != thread || port != pair[1]
                            || !("queued".equals(message.getData()) || "live".equals(message.getData())))
                        failure.set(new AssertionError("Wrong callback thread, endpoint or payload"));
                    received.countDown();
                }
            }, new Handler(thread.getLooper()));
            pair[0].postMessage(new WebMessage("live"));
            if (!received.await(3, TimeUnit.SECONDS) || failure.get() != null)
                throw new AssertionError("Message delivery failed", failure.get());
            expect(IllegalStateException.class, () -> transfer(view, new WebMessagePort[]{pair[1]}));
            WebMessagePort[] fresh = view.createWebMessageChannel();
            expect(IllegalStateException.class, () -> transfer(view, new WebMessagePort[]{fresh[1], fresh[1]}));
            WebView other = new WebView(new Application());
            expect(IllegalArgumentException.class, () -> transfer(other, new WebMessagePort[]{fresh[1]}));
            if (transfer(view, new WebMessagePort[]{fresh[1]}).length != 1)
                throw new AssertionError("Missing transferred endpoint");
            expect(IllegalStateException.class, () -> fresh[1].postMessage(new WebMessage("invalid")));
            expect(IllegalStateException.class, () -> transfer(view, new WebMessagePort[]{fresh[1]}));
            pair[0].close();
            expect(IllegalStateException.class, () -> pair[0].postMessage(new WebMessage("closed")));
        } finally { thread.quit(); thread.join(3000); }
        System.out.println("PASS: port delivery, queued messages, callback thread, transfer ownership and lifecycle");
    }
}
