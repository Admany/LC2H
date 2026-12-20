package org.admany.lc2h.util;

import java.util.function.Supplier;

public class FastThreadLocal<T> extends ThreadLocal<T> {
    private static final int SLOTS = 1024;
    private static final int MASK = SLOTS - 1;

    private static final class Slot {
        private final Thread owner;
        private Object value;

        private Slot(Thread owner, Object value) {
            this.owner = owner;
            this.value = value;
        }
    }

    private final Slot[] table = new Slot[SLOTS];
    private final Supplier<? extends T> initial;

    public FastThreadLocal() {
        this.initial = null;
    }

    public FastThreadLocal(Supplier<? extends T> initial) {
        this.initial = initial;
    }

    public static <S> FastThreadLocal<S> withInitial(Supplier<? extends S> supplier) {
        return new FastThreadLocal<>(supplier);
    }

    @Override
    protected T initialValue() {
        return initial == null ? null : initial.get();
    }

    @Override
    @SuppressWarnings("unchecked")
    public T get() {
        Thread current = Thread.currentThread();
        int index = (int) current.getId() & MASK;
        Slot slot = table[index];
        if (slot != null && slot.owner == current) {
            return (T) slot.value;
        }
        T value = super.get();
        table[index] = new Slot(current, value);
        return value;
    }

    @Override
    public void set(T value) {
        super.set(value);
        Thread current = Thread.currentThread();
        int index = (int) current.getId() & MASK;
        Slot slot = table[index];
        if (slot != null && slot.owner == current) {
            slot.value = value;
        } else {
            table[index] = new Slot(current, value);
        }
    }

    @Override
    public void remove() {
        Thread current = Thread.currentThread();
        if (initial == null) {
            super.set(null);
            int index = (int) current.getId() & MASK;
            Slot slot = table[index];
            if (slot != null && slot.owner == current) {
                slot.value = null;
            } else {
                table[index] = new Slot(current, null);
            }
            return;
        }
        super.remove();
        int index = (int) current.getId() & MASK;
        Slot slot = table[index];
        if (slot != null && slot.owner == current) {
            table[index] = null;
        }
    }
}
