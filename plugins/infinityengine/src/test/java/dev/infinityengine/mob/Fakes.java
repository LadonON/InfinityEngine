package dev.infinityengine.mob;

import com.destroystokyo.paper.entity.ai.MobGoals;
import dev.infinityengine.engine.ModelEngine;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.exception.UnimplementedOperationException;
import org.mockbukkit.mockbukkit.world.WorldMock;

/** Stand-ins for what MockBukkit hasn't implemented. */
public final class Fakes {
    private Fakes() {
    }

    /** Sets a mob's target, for tests outside this package. */
    public static void target(MobInstance mob, LivingEntity target) {
        mob.target(target);
    }

    /** A mock server with mob goals, which MockBukkit lacks: without them a test that spawns a mob is skipped, not run. */
    @SuppressWarnings("unchecked") // ServerMock.getBanList, seen again by subclassing it
    static ServerMock server() {
        return MockBukkit.mock(new ServerMock() {
            @Override
            public MobGoals getMobGoals() {
                return inert(MobGoals.class, Map.of());
            }
        });
    }

    /** Hands out mobs that take the calls MockBukkit hasn't implemented. */
    public static final class LenientWorld extends WorldMock {
        private final Map<UUID, Entity> lenient = new HashMap<>();

        @Override
        public List<Entity> getEntities() {
            return super.getEntities().stream().map(e -> lenient.getOrDefault(e.getUniqueId(), e)).toList();
        }

        @Override
        public <T extends Entity> T spawn(Location at, Class<T> type, Consumer<? super T> prepare) {
            T mob = lenient(type, super.spawn(at, type));
            lenient.put(mob.getUniqueId(), mob);
            prepare.accept(mob);
            return mob;
        }

        @Override
        public <T extends Entity> T spawn(Location at, Class<T> type, boolean randomize, Consumer<? super T> prepare) {
            return spawn(at, type, prepare);
        }
    }

    private static <T extends Entity> T lenient(Class<T> type, T real) {
        Map<String, Object> set = new HashMap<>();
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, method, args) -> {
            String name = method.getName();
            switch (name) {
                case "equals" -> {
                    return proxy == args[0];
                }
                case "setPersistent", "setTarget" -> {
                    set.put(name.substring(3), args[0]);
                    return null;
                }
                case "isPersistent" -> {
                    return set.getOrDefault("Persistent", true);
                }
                case "getTarget" -> {
                    return set.get("Target");
                }
                case "hasAI" -> {
                    return true;
                }
                default -> {
                }
            }
            try {
                return method.invoke(real, args);
            } catch (InvocationTargetException e) {
                if (e.getCause() instanceof UnimplementedOperationException) {
                    return nothing(method.getReturnType());
                }
                throw e.getCause();
            }
        }));
    }

    private static Object nothing(Class<?> type) {
        return type == boolean.class ? (Object) false : type == int.class ? (Object) 0 : type == double.class ? (Object) 0.0
                : type == float.class ? (Object) 0f : type == Map.class ? Map.of() : null;
    }

    public static <T> T inert(Class<T> type, Map<String, Integer> animations) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, method, args) ->
                method.getName().equals("animations") ? Optional.of(animations)
                        : method.getReturnType() == ModelEngine.Handle.class ? inert(ModelEngine.Handle.class, animations)
                        : nothing(method.getReturnType())));
    }
}
