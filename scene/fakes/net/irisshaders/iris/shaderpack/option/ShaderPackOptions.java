package net.irisshaders.iris.shaderpack.option;
import java.util.Optional;
import net.irisshaders.iris.shaderpack.option.values.OptionValues;
/** The pack of the scene has the option that the mod looks for, with 16 blocks. */
public class ShaderPackOptions implements OptionValues {
    public OptionValues getOptionValues() { return this; }
    public Optional<String> getStringValue(String n) { return Optional.empty(); }
    public String getStringValueOrDefault(String n) { return "16"; }
    public boolean getBooleanValueOrDefault(String n) { return true; }
    public OptionSet getOptionSet() { return new OptionSet(); }
}
