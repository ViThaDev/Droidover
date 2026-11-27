import java.util.*;

/** Compiled separately, then loaded through the production class rewriter. */
public final class GuestIteratorFixture {
    public static Iterator<?> concrete(ArrayList<?> list) { return list.iterator(); }
    public static Iterator<?> asList(List<?> list) { return list.iterator(); }
    public static Iterator<?> asCollection(Collection<?> list) { return list.iterator(); }
    public static Iterator<?> asIterable(Iterable<?> list) { return list.iterator(); }
    public static Iterator<?> asAbstractList(AbstractList<?> list) { return list.iterator(); }
    public static ListIterator<?> listIterator(List<?> list) { return list.listIterator(); }
    public static ListIterator<?> listIteratorAt(ArrayList<?> list, int index) { return list.listIterator(index); }
    public static int dispatch(ArrayList<Runnable> callbacks, int mode) {
        int count = 0;
        switch (mode) {
            case 7:
                for (Runnable callback : callbacks) { callback.run(); count++; }
                return count;
            case 9: return -1;
            default: return 0;
        }
    }
    public static int denseSwitch(ArrayList<Runnable> callbacks, int mode) {
        switch (mode) {
            case -2: return -2;
            case -1: return -1;
            case 0:
                for (Runnable callback : callbacks) callback.run();
                return 42;
            case 1: return 1;
            default: return 99;
        }
    }
}
