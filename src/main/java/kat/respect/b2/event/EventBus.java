package kat.respect.b2.event;

import java.lang.invoke.*;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class EventBus {
    public static final EventBus INSTANCE = new EventBus();

    // The fast-path dispatch table: maps event class directly to a pre-sorted, flat array of consumers
    private volatile Map<Class<? extends Event>, EventConsumer[]> dispatchTable = Collections.emptyMap();

    // Registry of all registered listeners
    private final Map<Object, List<ListenerRecord>> subscriberRegistry = new ConcurrentHashMap<>();

    private record ListenerRecord(Class<? extends Event> eventType, EventPriority priority, EventConsumer consumer) {}

    private EventBus() {
    }

    public synchronized void subscribe(Object subscriber) {
        if (subscriber == null || subscriberRegistry.containsKey(subscriber)) return;

        List<ListenerRecord> records = new ArrayList<>();
        MethodHandles.Lookup baseLookup = MethodHandles.lookup();

        Class<?> current = subscriber.getClass();
        while (current != null && current != Object.class) {
            for (Method method : current.getDeclaredMethods()) {
                if (!method.isAnnotationPresent(EventHandler.class)) continue;
                if (method.getParameterCount() != 1) continue;
                if (Modifier.isStatic(method.getModifiers())) continue;

                Class<?> paramType = method.getParameterTypes()[0];
                if (!Event.class.isAssignableFrom(paramType)) continue;

                @SuppressWarnings("unchecked")
                Class<? extends Event> eventType = (Class<? extends Event>) paramType;

                EventHandler annotation = method.getAnnotation(EventHandler.class);
                EventPriority priority = (annotation != null && annotation.priority() != null)
                        ? annotation.priority()
                        : EventPriority.NORMAL;

                method.setAccessible(true);
                EventConsumer consumer = createConsumer(baseLookup, subscriber, current, method, eventType);
                if (consumer != null) {
                    records.add(new ListenerRecord(eventType, priority, consumer));
                }
            }
            current = current.getSuperclass();
        }

        if (!records.isEmpty()) {
            subscriberRegistry.put(subscriber, records);
            rebuildDispatchTable();
        }
    }

    public synchronized void unsubscribe(Object subscriber) {
        if (subscriber == null) return;
        if (subscriberRegistry.remove(subscriber) != null) {
            rebuildDispatchTable();
        }
    }

    public synchronized void clear() {
        subscriberRegistry.clear();
        dispatchTable = Collections.emptyMap();
    }

    public boolean hasListeners(Class<? extends Event> eventType) {
        EventConsumer[] consumers = dispatchTable.get(eventType);
        return consumers != null && consumers.length > 0;
    }

    /**
     * Ultra-fast, zero-allocation lock-free dispatch loop.
     */
    public <T extends Event> T post(T event) {
        if (event == null) return null;
        EventConsumer[] consumers = dispatchTable.get(event.getClass());
        if (consumers == null) return event;

        boolean cancellable = event.isCancellable();
        for (int i = 0; i < consumers.length; i++) {
            if (cancellable && event.isCancelled()) {
                break;
            }
            try {
                consumers[i].accept(event);
            } catch (Throwable ignored) {
                // Safeguard against rouge listener exceptions
            }
        }
        return event;
    }

    @SuppressWarnings("unchecked")
    private EventConsumer createConsumer(MethodHandles.Lookup baseLookup, Object subscriber,
                                         Class<?> targetClass, Method method,
                                         Class<? extends Event> eventType) {
        try {
            MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(targetClass, baseLookup);
            MethodHandle targetHandle = lookup.unreflect(method);

            // Tier 1: LambdaMetafactory for direct JIT-inlinable bytecode execution
            try {
                CallSite site = LambdaMetafactory.metafactory(
                        lookup,
                        "accept",
                        MethodType.methodType(EventConsumer.class, targetClass),
                        MethodType.methodType(void.class, Event.class),
                        targetHandle,
                        MethodType.methodType(void.class, eventType)
                );
                return (EventConsumer) site.getTarget().invoke(subscriber);
            } catch (Throwable lmFailed) {
                // Tier 2: Exact MethodHandle adaptation
                MethodHandle adapted = targetHandle.asType(MethodType.methodType(void.class, Object.class, Event.class));
                return event -> {
                    try {
                        adapted.invokeExact(subscriber, event);
                    } catch (Throwable t) {
                        throw new RuntimeException(t);
                    }
                };
            }
        } catch (Throwable fallback) {
            // Tier 3: Standard Reflection Fallback
            return event -> {
                try {
                    method.invoke(subscriber, event);
                } catch (Throwable t) {
                    throw new RuntimeException(t);
                }
            };
        }
    }

    private synchronized void rebuildDispatchTable() {
        // Collect all distinct event classes and registered records
        Map<Class<? extends Event>, List<PrioritizedConsumer>> collector = new HashMap<>();

        for (List<ListenerRecord> list : subscriberRegistry.values()) {
            for (ListenerRecord rec : list) {
                collector.computeIfAbsent(rec.eventType(), k -> new ArrayList<>())
                        .add(new PrioritizedConsumer(rec.priority(), rec.consumer()));
            }
        }

        // Also build hierarchy mapping so child events trigger listeners registered on parent event classes
        Set<Class<? extends Event>> allEventTypes = new HashSet<>(collector.keySet());
        Map<Class<? extends Event>, EventConsumer[]> newTable = new ConcurrentHashMap<>();

        for (Class<? extends Event> type : allEventTypes) {
            List<PrioritizedConsumer> matched = new ArrayList<>();
            for (Map.Entry<Class<? extends Event>, List<PrioritizedConsumer>> entry : collector.entrySet()) {
                if (entry.getKey().isAssignableFrom(type)) {
                    matched.addAll(entry.getValue());
                }
            }
            // Sort by priority descending (HIGHEST first, LOWEST last)
            matched.sort((a, b) -> Integer.compare(b.priority.value, a.priority.value));

            EventConsumer[] array = new EventConsumer[matched.size()];
            for (int i = 0; i < matched.size(); i++) {
                array[i] = matched.get(i).consumer();
            }
            newTable.put(type, array);
        }

        this.dispatchTable = newTable;
    }

    private record PrioritizedConsumer(EventPriority priority, EventConsumer consumer) {}
}
