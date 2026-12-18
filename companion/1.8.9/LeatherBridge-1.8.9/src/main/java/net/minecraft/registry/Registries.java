package net.minecraft.registry;

public class Registries {
    public static class DummyRegistry {
        public Object getId(Object item) { return "minecraft:stone"; }
    }
    public static final DummyRegistry ITEM = new DummyRegistry();
}
