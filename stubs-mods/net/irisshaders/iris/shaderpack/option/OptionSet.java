package net.irisshaders.iris.shaderpack.option;
public class OptionSet {
    public native com.google.common.collect.ImmutableMap<String, MergedBooleanOption> getBooleanOptions();
    public native com.google.common.collect.ImmutableMap<String, MergedStringOption> getStringOptions();
}
