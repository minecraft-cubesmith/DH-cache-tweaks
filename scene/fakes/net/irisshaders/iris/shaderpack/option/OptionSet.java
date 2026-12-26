package net.irisshaders.iris.shaderpack.option;
import com.google.common.collect.ImmutableMap;
public class OptionSet {
    public ImmutableMap<String, MergedBooleanOption> getBooleanOptions() { return ImmutableMap.of(); }
    public ImmutableMap<String, MergedStringOption> getStringOptions() { return ImmutableMap.of("VPDH_OVERLAP", new MergedStringOption()); }
}
