package net.minecraft.client.render;

import org.joml.Matrix4f;

public class BufferBuilder {
    public BufferBuilder vertex(Matrix4f matrix, float x, float y, float z) { return this; }
    public BufferBuilder vertex(double x, double y, double z) { return this; }
    public BufferBuilder color(int r, int g, int b, int a) { return this; }
    public BufferBuilder color(float r, float g, float b, float a) { return this; }
    public Object end() { return new Object(); }
}
