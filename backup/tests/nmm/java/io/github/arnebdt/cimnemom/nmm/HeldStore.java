package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.store.StoreApplication;
import io.github.arnebdt.cimnemom.store.log.EventLog;
import io.github.arnebdt.cimnemom.store.log.EventLogs;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;

/** A store whose permanent storage can stop for one dataset, or reject its commits. The NMM service of the test uses this store. */
final class HeldStore implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    private enum State { HOLD, FAIL }

    private static final Map<String, State> STATES = new ConcurrentHashMap<>();
    private static ConfigurableApplicationContext store;

    /** This runs after the settings of the base class. Thus its address replaces the address of the usual store. */
    @Override
    public void initialize(ConfigurableApplicationContext context) {
        synchronized (STATES) {
            store = store != null ? store : start();
        }
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("held-store", Map.of("nmm.store-url", "http://localhost:" + ServerTestBase.portOf(store))));
    }

    private static ConfigurableApplicationContext start() {
        return ServerTestBase.startStore(StoreApplication.application().initializers(context -> context.getBeanFactory().addBeanPostProcessor(new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String name) {
                return bean instanceof EventLogs logs ? logs(logs) : bean;
            }
        })));
    }

    static void hold(String dataset) {
        STATES.put(dataset, State.HOLD);
    }

    /** From now on, the storage accepts no commit. The store does not repeat after this type of error. */
    static void fail(String dataset) {
        change(dataset, State.FAIL);
    }

    static void open(String dataset) {
        change(dataset, null);
    }

    private static void change(String dataset, State state) {
        synchronized (STATES) {
            if (state == null) {
                STATES.remove(dataset);
            } else {
                STATES.put(dataset, state);
            }
            STATES.notifyAll();
        }
    }

    private static void pass(String dataset) throws InterruptedException {
        synchronized (STATES) {
            while (STATES.get(dataset) == State.HOLD) {
                STATES.wait();
            }
            if (STATES.get(dataset) == State.FAIL) {
                throw new VersionException(Code.INVALID, "The second reading found a different content.");
            }
        }
    }

    /** The memory of the store needs its own objects. */
    private record Handler(EventLog log, String dataset) implements InvocationHandler {

        @Override
        public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] arguments) throws Throwable {
            if (method.getName().equals("equals")) {
                return log.equals(plain(arguments[0]));
            }
            if (method.getName().equals("append")) {
                pass(dataset);
                arguments[1] = ((List<?>) arguments[1]).stream().map(EventLog.Entry.class::cast).map(entry -> new EventLog.Entry(entry.event(), entry.changes(), entry.created(),
                        entry.copies().entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, copy -> plain(copy.getValue()))), entry.replaced())).toList();
            } else if (method.getName().equals("graphs")) {
                arguments[0] = ((Map<?, ?>) arguments[0]).entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, item -> plain((EventLog.Stored) item.getValue())));
            }
            return call(log, method, arguments);
        }
    }

    private static Object call(Object target, java.lang.reflect.Method method, Object[] arguments) throws Throwable {
        try {
            return method.invoke(target, arguments);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private static Object plain(Object log) {
        return log != null && Proxy.isProxyClass(log.getClass()) && Proxy.getInvocationHandler(log) instanceof Handler handler ? handler.log() : log;
    }

    private static EventLog.Stored plain(EventLog.Stored stored) {
        return new EventLog.Stored((EventLog) plain(stored.log()), stored.commit(), stored.isSnapshot());
    }

    private static EventLogs logs(EventLogs logs) {
        return (EventLogs) Proxy.newProxyInstance(HeldStore.class.getClassLoader(), new Class<?>[] {EventLogs.class}, (proxy, method, arguments) -> {
            if (method.getName().equals("newest")) {
                var plain = new HashMap<Object, Object>();
                ((Collection<?>) arguments[0]).forEach(log -> plain.put(plain(log), log));
                var result = new HashMap<Object, Object>();
                ((Map<?, ?>) call(logs, method, new Object[] {plain.keySet()})).forEach((log, number) -> result.put(plain.get(log), number));
                return result;
            }
            var result = call(logs, method, arguments);
            return result instanceof EventLog log ? Proxy.newProxyInstance(HeldStore.class.getClassLoader(), new Class<?>[] {EventLog.class}, new Handler(log, (String) arguments[0])) : result;
        });
    }
}
