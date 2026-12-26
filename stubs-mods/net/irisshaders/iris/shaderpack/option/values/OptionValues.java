package net.irisshaders.iris.shaderpack.option.values;
public interface OptionValues { java.util.Optional<String> getStringValue(String n); String getStringValueOrDefault(String n); boolean getBooleanValueOrDefault(String n); net.irisshaders.iris.shaderpack.option.OptionSet getOptionSet(); }
