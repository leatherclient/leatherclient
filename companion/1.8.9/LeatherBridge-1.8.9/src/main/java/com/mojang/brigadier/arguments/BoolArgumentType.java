package com.mojang.brigadier.arguments;

public class BoolArgumentType {
    public static Object bool() { return new Object(); }
    public static boolean getBool(Object ctx, String name) { return false; }
}
