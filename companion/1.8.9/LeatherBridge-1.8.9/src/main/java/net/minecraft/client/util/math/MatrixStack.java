package net.minecraft.client.util.math;

import org.joml.Matrix4f;

public class MatrixStack {
    public class Entry {
        public Matrix4f getPositionMatrix() { return new Matrix4f(); }
    }
    public Entry peek() { return new Entry(); }
}
