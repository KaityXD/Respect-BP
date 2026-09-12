package kat.respect.b2.event;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public final class EventBus {
    public static final EventBus INSTANCE = new EventBus();

    private final Map<Class<? extends Event>, List<ListenerWrapper>> listeners = new ConcurrentHashMap<>();

    private EventBus() {
    }

    public void subscribe(Object subscriber) {
        MethodHandles.Lookup lookup = MethodHandles.lookup();
        for (Method method : subscriber.getClass().getDeclaredMethods()) {
            if (!method.isAnnotationPresent(EventHandler.class)) continue;
            if (method.getParameterCount() != 1) continue;
            Class<?> paramType = method.getParameterTypes()[0];
            if (!Event.class.isAssignableFrom(paramType)) continue;

            @SuppressWarnings("unchecked")
            Class<? extends Event> eventType = (Class<? extends Event>) paramType;
            EventPriority priority = EventPriority.NORMAL;
            try {
                EventHandler handler = method.getAnnotation(EventHandler.class);
                if (handler != null) {
                    priority = handler.priority();
                }
            } catch (Throwable ignored) {
                priority = EventPriority.NORMAL;
            }
            if (priority == null) {
                priority = EventPriority.NORMAL;
            }

            method.setAccessible(true);
            try {
                MethodHandle handle = lookup.unreflect(method);
                ListenerWrapper wrapper = new ListenerWrapper(subscriber, handle, method.getName(), priority);
                listeners.compute(eventType, (k, currentList) -> {
                    List<ListenerWrapper> list = currentList == null ? new CopyOnWriteArrayList<>() : currentList;
                    boolean exists = false;
                    for (ListenerWrapper w : list) {
                        if (w.subscriber == subscriber && w.methodName.equals(method.getName())) {
                            exists = true;
                            break;
                        }
                    }
                    if (!exists) {
                        List<ListenerWrapper> newList = new ArrayList<>(list);
                        newList.add(wrapper);
                        newList.sort(Comparator.comparingInt(w -> -w.priority.value));
                        return new CopyOnWriteArrayList<>(newList);
                    }
                    return list;
                });
            } catch (IllegalAccessException ignored) {
            }
        }
    }

    public void unsubscribe(Object subscriber) {
        for (Map.Entry<Class<? extends Event>, List<ListenerWrapper>> entry : listeners.entrySet()) {
            List<ListenerWrapper> list = entry.getValue();
            if (list != null) {
                list.removeIf(w -> w.subscriber == subscriber);
            }
        }
    }

    public void clear() {
        listeners.clear();
    }

    public boolean hasListeners(Class<? extends Event> eventType) {
        List<ListenerWrapper> list = listeners.get(eventType);
        return list != null && !list.isEmpty();
    }

    public <T extends Event> T post(T event) {
        List<ListenerWrapper> wrappers = listeners.get(event.getClass());
        if (wrappers == null || wrappers.isEmpty()) return event;
        for (int i = 0; i < wrappers.size(); i++) {
            ListenerWrapper wrapper = wrappers.get(i);
            if (event.isCancellable() && event.isCancelled()) break;
            try {
                wrapper.handle.invoke(wrapper.subscriber, event);
            } catch (Throwable ignored) {
            }
        }
        return event;
    }

    private record ListenerWrapper(Object subscriber, MethodHandle handle, String methodName, EventPriority priority) {
    }
}
