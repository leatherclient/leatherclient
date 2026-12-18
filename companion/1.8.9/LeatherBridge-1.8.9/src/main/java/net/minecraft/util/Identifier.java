package net.minecraft.util;

public class Identifier {
    private final String namespace;
    private final String path;

    public Identifier(String namespace, String path) {
        this.namespace = namespace;
        this.path = path;
    }
    public Identifier(String id) {
        String[] parts = id.split(":", 2);
        this.namespace = parts.length > 1 ? parts[0] : "minecraft";
        this.path = parts.length > 1 ? parts[1] : parts[0];
    }
    public static Identifier of(String namespace, String path) {
        return new Identifier(namespace, path);
    }
    public String getNamespace() { return namespace; }
    public String getPath() { return path; }
}
