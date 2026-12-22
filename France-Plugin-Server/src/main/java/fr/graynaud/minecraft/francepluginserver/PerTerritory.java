package fr.graynaud.minecraft.francepluginserver;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * One instance of a service per territory, created on first use, once, even when several threads ask at the same time
 * (chunk generation, HTTP requests). A constructor may ask for other services, never for one that asks back for it.
 */
public final class PerTerritory<T> {

    private final Map<Territory, T> instances = new ConcurrentHashMap<>();

    private final Function<Territory, T> factory;

    public PerTerritory(Function<Territory, T> factory) {
        this.factory = factory;
    }

    public T get(Territory territory) {
        T instance = this.instances.get(territory);
        return instance != null ? instance : this.instances.computeIfAbsent(territory, this.factory);
    }
}
