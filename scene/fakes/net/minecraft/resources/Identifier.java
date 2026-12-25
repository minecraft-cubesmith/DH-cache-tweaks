package net.minecraft.resources;
public final class Identifier {
    private final String namespace, path;
    private Identifier(String namespace, String path) { this.namespace = namespace; this.path = path; }
    public static Identifier fromNamespaceAndPath(String namespace, String path) { return new Identifier(namespace, path); }
    public static Identifier withDefaultNamespace(String path) { return new Identifier("minecraft", path); }
    public static Identifier parse(String name) { int i = name.indexOf(':'); return i < 0 ? withDefaultNamespace(name) : new Identifier(name.substring(0, i), name.substring(i + 1)); }
    public String getPath() { return path; }
    public String getNamespace() { return namespace; }
    public String toString() { return namespace + ":" + path; }
    public boolean equals(Object o) { return o instanceof Identifier i && i.toString().equals(toString()); }
    public int hashCode() { return toString().hashCode(); }
}
