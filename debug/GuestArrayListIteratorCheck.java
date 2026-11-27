import com.macapk.loader.ClassFileRewriter;
import com.macapk.loader.GuestArrayListIterators;
import java.nio.file.*;
import java.util.*;

public final class GuestArrayListIteratorCheck extends ClassLoader {
    static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    static void fails(Class<? extends Throwable> type, Runnable action) {
        try { action.run(); } catch (Throwable t) {
            if (type.isInstance(t)) return;
            throw new AssertionError("Expected " + type + ", got " + t, t);
        }
        throw new AssertionError("Expected " + type);
    }
    Class<?> fixture(byte[] bytes) { return defineClass("GuestIteratorFixture", bytes, 0, bytes.length); }
    public static void main(String[] args) throws Exception {
        byte[] raw = Files.readAllBytes(Path.of(args[0]));
        var result = ClassFileRewriter.maybeRewrite(raw, "GuestIteratorFixture");
        check(result.rewritten, "Production rewriter including prescan must route iterator calls");
        var fixture = new GuestArrayListIteratorCheck().fixture(result.bytes);
        for (String method : List.of("concrete", "asList", "asCollection", "asIterable", "asAbstractList")) {
            Class<?> type = switch (method) {
                case "concrete" -> ArrayList.class;
                case "asList" -> List.class;
                case "asCollection" -> Collection.class;
                case "asIterable" -> Iterable.class;
                default -> AbstractList.class;
            };
            var list = new ArrayList<>(List.of("last"));
            Iterator<?> it = (Iterator<?>) fixture.getMethod(method, type).invoke(null, list);
            check(it.next().equals("last"), method + " original item");
            list.clear();
            check(!it.hasNext(), method + " stable Android end after external final removal");
            fails(ConcurrentModificationException.class, it::next);
        }
        var stock = new ArrayList<>(List.of("last"));
        var host = stock.iterator(); host.next(); stock.clear();
        check(host.hasNext(), "Host bookkeeping retains OpenJDK behavior");
        fails(ConcurrentModificationException.class, host::next);

        var list = new ArrayList<>(List.of("a", "b"));
        var it = GuestArrayListIterators.iterator(list);
        it.next(); list.remove(1);
        check(it.hasNext(), "Unexhausted iterator remains fail-fast");
        fails(ConcurrentModificationException.class, it::next);
        list = new ArrayList<>(List.of("a"));
        it = GuestArrayListIterators.iterator(list); it.next(); it.remove();
        check(!it.hasNext() && list.isEmpty(), "Iterator removal updates the limit");
        fails(IllegalStateException.class, it::remove);
        fails(NoSuchElementException.class, it::next);
        list = new ArrayList<>(); it = GuestArrayListIterators.iterator(list); list.add("later");
        check(!it.hasNext(), "External append cannot revive exhausted iterator");
        fails(ConcurrentModificationException.class, it::next);

        var seq = new ArrayList<>(List.of("a", "b"));
        @SuppressWarnings("unchecked") var li = (ListIterator<String>) fixture.getMethod("listIterator", List.class).invoke(null, seq);
        li.add("x"); check(li.next().equals("a"), "List iterator add");
        li.set("A"); check(li.previous().equals("A"), "List iterator set/previous");
        li.remove(); check(li.next().equals("b") && !li.hasNext(), "Remove after previous preserves cursor");
        @SuppressWarnings("unchecked") var tail = (ListIterator<String>) fixture.getMethod("listIteratorAt", ArrayList.class, int.class).invoke(null, seq, seq.size());
        check(tail.hasPrevious() && tail.previous().equals("b"), "Indexed list iterator");
        fails(IndexOutOfBoundsException.class, () -> GuestArrayListIterators.listIterator(seq, -1));
        var remaining = GuestArrayListIterators.iterator(new ArrayList<>(List.of(1, 2, 3)));
        check(remaining.next() == 1, "First item");
        var values = new ArrayList<Integer>(); remaining.forEachRemaining(values::add);
        check(values.equals(List.of(2,3)) && !remaining.hasNext(), "forEachRemaining and end state");
        remaining.remove(); fails(IllegalStateException.class, remaining::remove);
        fails(NullPointerException.class, () -> GuestArrayListIterators.iterator(null));
        fails(NullPointerException.class, () -> remaining.forEachRemaining(null));

        var callbacks = new ArrayList<Runnable>(); callbacks.add(callbacks::clear);
        check(fixture.getMethod("dispatch", ArrayList.class, int.class).invoke(null, callbacks, 7).equals(1),
            "LG pattern: last listener unregisters itself; setup continues through verified switch/loop");
        callbacks.add(callbacks::clear);
        check(fixture.getMethod("denseSwitch", ArrayList.class, int.class).invoke(null, callbacks, 0).equals(42),
            "Tableswitch with negative keys preserves code alignment and stack maps");
        var linked = new LinkedList<>(List.of(1));
        check(GuestArrayListIterators.iterator(linked).getClass() == linked.iterator().getClass(), "Other collections unchanged");
        class Custom extends ArrayList<Integer> {
            final ListIterator<Integer> custom = new LinkedList<>(List.of(99)).listIterator();
            public Iterator<Integer> iterator() { return custom; }
            public ListIterator<Integer> listIterator() { return custom; }
        }
        var custom = new Custom();
        check(GuestArrayListIterators.iterator(custom) == custom.custom, "Custom iterator unchanged");
        check(GuestArrayListIterators.listIterator(custom) == custom.custom, "Custom no-argument overload preserved");
        System.out.println("PASS: real guest rewrite, Android stable iteration limits, fail-fast checks, list mutations, custom collections and LG listener pattern");
    }
}
