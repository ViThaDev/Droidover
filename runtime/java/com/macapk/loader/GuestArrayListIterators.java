package com.macapk.loader;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.ListIterator;
import java.util.function.Consumer;

/** Android ArrayList iterators keep an initial size limit for hasNext().
 * OpenJDK instead compares the cursor with the changing list size. This matters
 * when the final callback removes itself: Android finishes iteration, while the
 * host incorrectly tries another next(). Delegate all access/mutation to the
 * original iterator so its fail-fast checks and errors remain intact.
 *
 * Applied only at guest call sites and only to ordinary ArrayList instances.
 * Custom collection/subclass iterators and runtime-owned collections are intact.
 * Source contract: libcore/ojluni/src/main/java/java/util/ArrayList.java, Itr.
 */
public final class GuestArrayListIterators {
    private GuestArrayListIterators() {}

    public static <E> Iterator<E> iterator(Iterable<E> owner) {
        Iterator<E> delegate = owner.iterator();
        return owner.getClass() == ArrayList.class
            ? new BoundedIterator<>(delegate, ((ArrayList<?>) owner).size()) : delegate;
    }

    public static <E> ListIterator<E> listIterator(List<E> owner) {
        ListIterator<E> delegate = owner.listIterator();
        return owner.getClass() == ArrayList.class
            ? new BoundedListIterator<>(delegate, owner.size(), 0) : delegate;
    }

    public static <E> ListIterator<E> listIterator(List<E> owner, int index) {
        ListIterator<E> delegate = owner.listIterator(index);
        return owner.getClass() == ArrayList.class
            ? new BoundedListIterator<>(delegate, owner.size(), index) : delegate;
    }

    private static class BoundedIterator<E> implements Iterator<E> {
        final Iterator<E> delegate;
        int cursor, limit;
        BoundedIterator(Iterator<E> delegate, int limit) {
            this.delegate = delegate;
            this.limit = limit;
        }
        public boolean hasNext() { return cursor < limit; }
        public E next() {
            E value = delegate.next();
            cursor++;
            return value;
        }
        public void remove() {
            delegate.remove();
            cursor--;
            limit--;
        }
        public void forEachRemaining(Consumer<? super E> action) {
            java.util.Objects.requireNonNull(action);
            int[] count = {0};
            delegate.forEachRemaining(value -> { action.accept(value); count[0]++; });
            cursor += count[0];
        }
    }

    private static final class BoundedListIterator<E> extends BoundedIterator<E>
            implements ListIterator<E> {
        final ListIterator<E> list;
        BoundedListIterator(ListIterator<E> delegate, int limit, int index) {
            super(delegate, limit);
            list = delegate;
            cursor = index;
        }
        public boolean hasPrevious() { return list.hasPrevious(); }
        public E previous() {
            E value = list.previous();
            cursor--;
            return value;
        }
        public int nextIndex() { return list.nextIndex(); }
        public int previousIndex() { return list.previousIndex(); }
        public void set(E value) { list.set(value); }
        public void add(E value) {
            list.add(value);
            cursor = list.nextIndex();
            limit++;
        }
        public void remove() {
            list.remove();
            cursor = list.nextIndex();
            limit--;
        }
    }
}
