package kat.respect.b2.event;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class EventBus {
    public static final EventBus INSTANCE = new EventBus();

    private final Map<Class<? extends Event>, ListenerInvoker[]> listenerCache = new ConcurrentHashMap<>();
    private final Map<Object, List<RegisteredListener>> subscribers = new ConcurrentHashMap<>();

    private record RegisteredListener(Class<? extends Event> eventType, ListenerInvoker invoker) {}

    private record ListenerInvoker(Object subscriber, MethodHandle handle, Method method, EventPriority priority)
            implements Comparable<ListenerInvoker> {
        @Override
        public int compareTo(ListenerInvoker other) {
            return Integer.compare(other.priority.value, this.priority.value);
        }

        public void invoke(Event event) {
            try {
                if (handle != null) {
                    handle.invokeExact(subscriber, event);
                } else {
                    method.invoke(subscriber, event);
                }
            } catch (Throwable t) {
                // In case of unexpected invocation exception, prevent breaking the pipeline
            }
        }
    }

    private EventBus() {
    }

    public synchronized void subscribe(Object subscriber) {
        if (subscriber == null || subscribers.containsKey(subscriber)) return;

        List<RegisteredListener> registered = new ArrayList<>();
        MethodHandles.Lookup baseLookup = MethodHandles.lookup();

        Class<?> current = subscriber.getClass();
        while (current != null && current != Object.class) {
            for (Method method : current.getDeclaredMethods()) {
                if (!method.isAnnotationPresent(EventHandler.class)) continue;
                if (method.getParameterCount() != 1) continue;

                Class<?> paramType = method.getParameterTypes()[0];
                if (!Event.class.isAssignableFrom(paramType)) continue;

                @SuppressWarnings("unchecked")
                Class<? extends Event> eventType = (Class<? extends Event>) paramType;

                EventHandler annotation = method.getAnnotation(EventHandler.class);
                EventPriority priority = (annotation != null && annotation.priority() != null)
                        ? annotation.priority()
                        : EventPriority.NORMAL;

                method.setAccessible(true);
                MethodHandle handle = null;
                try {
                    MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(current, baseLookup);
                    MethodHandle raw = lookup.unreflect(method);
                    handle = raw.asType(MethodType.methodType(void.class, Object.class, Event.class));
                } catch (Throwable ignored) {
                    // Fallback to reflective method.invoke
                }

                ListenerInvoker invoker = new ListenerInvoker(subscriber, handle, method, priority);
                registered.add(new RegisteredListener(eventType, invoker));
            }
            current = current.getSuperclass();
        }

        if (!registered.isEmpty()) {
            subscribers.put(subscriber, registered);
            rebuildCache();
        }
    }

    public synchronized void unsubscribe(Object subscriber) {
        if (subscriber == null) return;
        if (subscribers.remove(subscriber) != null) {
            rebuildCache();
        }
    }

    public synchronized void clear() {
        subscribers.clear();
        listenerCache.clear();
    }

    public boolean hasListeners(Class<? extends Event> eventType) {
        ListenerInvoker[] invokers = listenerCache.get(eventType);
        return invokers != null && invokers.length > 0;
    }

    public <T extends Event> T post(T event) {
        if (event == null) return null;
        ListenerInvoker[] invokers = listenerCache.get(event.getClass());
        if (invokers == null || invokers.length == 0) return event;

        boolean cancellable = event.isCancellable();
        for (ListenerInvoker invoker : invokers) {
            if (cancellable && event.isCancelled()) {
                break;
            }
            invoker.invoke(event);
        }
        return event;
    }

    private synchronized void rebuildCache() {
        Map<Class<? extends Event>, List<ListenerInvoker>> map = new HashMap<>();

        for (List<RegisteredListener> list : subscribers.values()) {
            for (RegisteredListener entry : list) {
                map.computeIfAbsent(entry.eventType(), k -> new ArrayList<>()).add(entry.invoker());
            }
        }

        listenerCache.clear();
        for (Map.Entry<Class<? extends Event>, List<ListenerInvoker>> entry : map.entrySet()) {
            List<ListenerInvoker> list = entry.getValue();
            list.sort(null);
            listenerCache.put(entry.getKey(), list.toArray(new ListenerInvoker[0]));
        }
    }
}
