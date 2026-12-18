package com.mojang.brigadier.arguments;

public class StringArgumentType {
    public static Object string() { return new Object(); }
    public static Object greedyString() { return new Object(); }
    public static String getString(Object ctx, String name) { return ""; }
}
