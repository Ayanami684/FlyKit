package io.github.aiexile.flykit;

import java.lang.reflect.*;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Cache per loaded class, including misses. Hook targets must be declared on the intended owner. */
final class RomAccess {
    private RomAccess() {}
    private record Key(String name, Class<?> result, List<Class<?>> args, boolean declared, boolean statik) {}
    private static final ClassValue<ConcurrentHashMap<Key, Optional<AccessibleObject>>> CACHE = new ClassValue<>() {
        @Override protected ConcurrentHashMap<Key, Optional<AccessibleObject>> computeValue(Class<?> type) {
            return new ConcurrentHashMap<>();
        }
    };

    private static AccessibleObject resolve(Class<?> type, Key key) {
        return CACHE.get(type).computeIfAbsent(key, k -> {
            for (Class<?> c = type; c != null; c = k.declared ? null : c.getSuperclass()) {
                try {
                    AccessibleObject member;
                    Class<?> result;
                    if (k.args == null) {
                        Field f = c.getDeclaredField(k.name);
                        member = f;
                        result = f.getType();
                    } else {
                        Method m = c.getDeclaredMethod(k.name, k.args.toArray(new Class<?>[0]));
                        member = m;
                        result = m.getReturnType();
                    }
                    if (Modifier.isStatic(((Member) member).getModifiers()) != k.statik
                            || !k.result.isAssignableFrom(result)) break;
                    member.setAccessible(true);
                    return Optional.of(member);
                } catch (NoSuchFieldException | NoSuchMethodException ignored) { /* Check parent. */ }
            }
            return Optional.empty();
        }).orElse(null);
    }

    static Field field(Class<?> type, Class<?> expected, String... names) throws NoSuchFieldException {
        for (String name : names) {
            Field f = (Field) resolve(type, new Key(name, expected, null, false, false));
            if (f != null) return f;
        }
        throw new NoSuchFieldException(type.getName() + "." + String.join("/", names));
    }

    static Method method(Class<?> type, Class<?> result, String name, Class<?>... args) throws NoSuchMethodException {
        return require(type, new Key(name, result, List.of(args), false, false));
    }

    static Method staticMethod(Class<?> type, Class<?> result, String name, Class<?>... args) throws NoSuchMethodException {
        return require(type, new Key(name, result, List.of(args), false, true));
    }

    static Method hook(Class<?> type, Class<?> result, String name, Class<?>... args) throws NoSuchMethodException {
        return require(type, new Key(name, result, List.of(args), true, false));
    }

    private static Method require(Class<?> type, Key key) throws NoSuchMethodException {
        Method m = (Method) resolve(type, key);
        if (m == null) throw new NoSuchMethodException(type.getName() + "." + key.name + key.args);
        return m;
    }

    /** Read a zero-argument getter or instance field, with explicit aliases and no type coercion. */
    interface Reader {
        Object read(Object target) throws ReflectiveOperationException;
    }

    static Reader reader(Class<?> type, Class<?> expected, String... names) throws NoSuchFieldException {
        for (String name : names) {
            Method method = (Method) resolve(type, new Key(name, expected, List.of(), false, false));
            if (method != null) return target -> method.invoke(target);
            Field field = (Field) resolve(type, new Key(name, expected, null, false, false));
            if (field != null) return field::get;
        }
        throw new NoSuchFieldException(type.getName() + "." + String.join("/", names));
    }
}
