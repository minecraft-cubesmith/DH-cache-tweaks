package net.minecraft.client.renderer;
import java.util.*;
/** The real one needs a library of the game that is not on Maven Central. */
public record ShaderDefines(Map<String, String> values, Set<String> flags) {
    public static final ShaderDefines EMPTY = new ShaderDefines(Map.of(), Set.of());
    public static Builder builder() { return new Builder(); }
    public ShaderDefines withOverrides(ShaderDefines o) { if (isEmpty()) return o; if (o.isEmpty()) return this; var v = new LinkedHashMap<>(values); v.putAll(o.values); var f = new LinkedHashSet<>(flags); f.addAll(o.flags); return new ShaderDefines(v, f); }
    public String asSourceDirectives() { var b = new StringBuilder(); values.forEach((k, v) -> b.append("#define ").append(k).append(' ').append(v).append('\n')); flags.forEach(f -> b.append("#define ").append(f).append('\n')); return b.toString(); }
    public boolean isEmpty() { return values.isEmpty() && flags.isEmpty(); }
    public static class Builder {
        private final Map<String, String> values = new LinkedHashMap<>(); private final Set<String> flags = new LinkedHashSet<>();
        public Builder define(String n, String v) { values.put(n, v); return this; }
        public Builder define(String n, int v) { return define(n, String.valueOf(v)); }
        public Builder define(String n, float v) { return define(n, String.valueOf(v)); }
        public Builder define(String n) { flags.add(n); return this; }
        public ShaderDefines build() { return new ShaderDefines(values, flags); }
    }
}
