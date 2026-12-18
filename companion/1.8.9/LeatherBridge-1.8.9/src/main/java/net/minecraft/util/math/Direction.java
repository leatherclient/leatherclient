package net.minecraft.util.math;

public enum Direction {
    NORTH, SOUTH, WEST, EAST, UP, DOWN;
    public String getName() { return name().toLowerCase(); }
    public String asString() { return name().toLowerCase(); }
}
