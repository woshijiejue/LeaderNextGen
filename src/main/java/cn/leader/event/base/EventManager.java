package cn.leader.event.base;

import cn.leader.Client;
import cn.leader.event.base.annotation.EventPriority;
import cn.leader.event.base.annotation.EventTarget;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public class EventManager {
    private final Map<Method, Class<?>> registeredMethodMap;
    private final Map<Method, Object> methodObjectMap;
    private final Map<Class<? extends Event>, List<Method>> priorityMethodMap;

    public EventManager() {
        registeredMethodMap = new ConcurrentHashMap<>();
        methodObjectMap = new ConcurrentHashMap<>();
        priorityMethodMap = new ConcurrentHashMap<>();
    }

    public void register(Object... obj) {
        for(Object object : obj){
            register(object);
        }
    }

    public void register(Object obj) {
        Class<?> clazz = obj.getClass();
        Method[] methods;

        // getDeclaredMethods 会解析所有方法签名，只要有一个依赖缺类就会抛 NoClassDefFoundError，
        // 这里兜住，别让一个缺库把整个游戏带崩
        try {
            methods = clazz.getDeclaredMethods();
        } catch (Throwable throwable) {
            Client.logger.warn("Cannot register {}: {}", clazz.getName(), throwable.toString());
            return;
        }

        for (Method method : methods) {
            Annotation[] annotations = method.getDeclaredAnnotations();

            for (Annotation annotation : annotations) {
                if (annotation.annotationType() == EventTarget.class && method.getParameterTypes().length == 1) {
                    registeredMethodMap.put(method, method.getParameterTypes()[0]);
                    methodObjectMap.put(method, obj);

                    Class<? extends Event> eventClass = method.getParameterTypes()[0].asSubclass(Event.class);
                    priorityMethodMap.computeIfAbsent(eventClass, k -> new CopyOnWriteArrayList<>()).add(method);
                }
            }
        }
    }

    public void unregister(Object obj) {
        Class<?> clazz = obj.getClass();
        Method[] methods;

        try {
            methods = clazz.getDeclaredMethods();
        } catch (Throwable throwable) {
            Client.logger.warn("Cannot unregister {}: {}", clazz.getName(), throwable.toString());
            return;
        }

        for (Method method : methods) {
            if (registeredMethodMap.containsKey(method)) {
                registeredMethodMap.remove(method);
                methodObjectMap.remove(method);
                Class<? extends Event> eventClass = method.getParameterTypes()[0].asSubclass(Event.class);
                List<Method> priorityMethods = priorityMethodMap.get(eventClass);
                if (priorityMethods != null) {
                    priorityMethods.remove(method);
                }
            }
        }
    }

    public void call(Event event) {
        Class<? extends Event> eventClass = event.getClass();

        List<Method> methods = priorityMethodMap.get(eventClass);
        if (methods != null) {
            methods.sort(Comparator.comparingInt(method -> {
                EventPriority priority = method.getAnnotation(EventPriority.class);
                return (priority != null) ? priority.value() : 10;
            }));

            for (Method method : methods) {
                Object obj = methodObjectMap.get(method);
                method.setAccessible(true);
                try {
                    method.invoke(obj, event);
                } catch (Exception e) {
                    Client.logger.debug(e.getMessage());
                }
            }
        }

    }
}
