package org.crazycake.shiro.common;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reaches the ServletRequest through reflection, so the same class works with both the javax and the jakarta
 * flavor of shiro-web: they share class names, but their methods take javax.servlet or jakarta.servlet types.
 */
public final class ServletRequests {

    private static final String[] SERVLET_REQUEST_TYPES = {"jakarta.servlet.ServletRequest", "javax.servlet.ServletRequest"};

    private static final Map<Class<?>, Methods> METHODS = new ConcurrentHashMap<>();

    private ServletRequests() {
    }

    /**
     * @param requestPairSource a shiro-web object holding the request, e.g. WebSessionKey or WebSessionContext
     * @return the ServletRequest, or null if there's none
     */
    public static Object getServletRequest(Object requestPairSource) {
        try {
            return requestPairSource.getClass().getMethod("getServletRequest").invoke(requestPairSource);
        } catch (NoSuchMethodException e) {
            return null;
        } catch (IllegalAccessException | InvocationTargetException e) {
            throw new IllegalStateException("Cannot get the ServletRequest from " + requestPairSource, e);
        }
    }

    public static Object getAttribute(Object request, String name) {
        return invoke(methods(request).getAttribute, request, name);
    }

    public static void setAttribute(Object request, String name, Object value) {
        invoke(methods(request).setAttribute, request, name, value);
    }

    private static Object invoke(Method method, Object request, Object... args) {
        try {
            return method.invoke(request, args);
        } catch (IllegalAccessException | InvocationTargetException e) {
            throw new IllegalStateException("Cannot call " + method.getName() + " on " + request, e);
        }
    }

    /**
     * Methods are looked up on the public ServletRequest interface, the request's own class may not be public.
     */
    private static Methods methods(Object request) {
        return METHODS.computeIfAbsent(request.getClass(), requestClass -> {
            for (String typeName : SERVLET_REQUEST_TYPES) {
                try {
                    Class<?> type = Class.forName(typeName, false, requestClass.getClassLoader());
                    if (type.isAssignableFrom(requestClass)) {
                        return new Methods(type.getMethod("getAttribute", String.class),
                                type.getMethod("setAttribute", String.class, Object.class));
                    }
                } catch (ClassNotFoundException e) {
                    // this servlet API isn't on the classpath, try the other one
                } catch (NoSuchMethodException e) {
                    throw new IllegalStateException(e);
                }
            }
            throw new IllegalArgumentException("Not a ServletRequest: " + requestClass);
        });
    }

    private static final class Methods {
        private final Method getAttribute;
        private final Method setAttribute;

        private Methods(Method getAttribute, Method setAttribute) {
            this.getAttribute = getAttribute;
            this.setAttribute = setAttribute;
        }
    }
}
