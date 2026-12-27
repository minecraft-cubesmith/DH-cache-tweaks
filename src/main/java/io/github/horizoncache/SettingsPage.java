package io.github.horizoncache;

import java.util.function.Consumer;
import java.util.function.Supplier;
import net.caffeinemc.mods.sodium.api.config.ConfigEntryPoint;
import net.caffeinemc.mods.sodium.api.config.option.ControlValueFormatter;
import net.caffeinemc.mods.sodium.api.config.option.Range;
import net.caffeinemc.mods.sodium.api.config.structure.ConfigBuilder;
import net.caffeinemc.mods.sodium.api.config.structure.OptionBuilder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Adds the settings to the video settings of Sodium. */
public final class SettingsPage implements ConfigEntryPoint {
    private static final String ID = "horizoncache";

    @Override
    public void registerConfigLate(ConfigBuilder builder) {
        Settings settings = HorizonCache.SETTINGS;
        settings.refresh(System.nanoTime());
        builder.registerOwnModOptions().addPage(builder.createOptionPage()
            .setName(Component.translatable("horizoncache.page"))
            .addOptionGroup(builder.createOptionGroup()
                .addOption(flag(builder, "enabled", true, value -> settings.enabled = value, () -> settings.enabled))
                .addOption(number(builder, "start", 256, 128, 1024, 64, value -> settings.start = value,
                    () -> settings.start))
                .addOption(refresh(builder, settings))
                .addOption(flag(builder, "needed", true, value -> settings.needed = value, () -> settings.needed))
                .addOption(number(builder, "interval", 25, 0, Settings.LONGEST, Settings.STEP,
                    value -> settings.interval = value, () -> settings.interval))
                .addOption(number(builder, "pixels", 10, 1, 24, 1, value -> settings.pixels = value,
                    () -> settings.pixels))
                .addOption(flag(builder, "steady", true, value -> settings.steady = value, () -> settings.steady))
                .addOption(flag(builder, "turns", true, value -> settings.takeTurns = value,
                    () -> settings.takeTurns))
                .addOption(flag(builder, "water", true, value -> settings.water = value, () -> settings.water)))
            .addOptionGroup(builder.createOptionGroup()
                .addOption(flag(builder, "hidden", true, value -> settings.skipHidden = value,
                    () -> settings.skipHidden))
                .addOption(flag(builder, "covered", true, value -> settings.skipCovered = value,
                    () -> settings.skipCovered))
                .addOption(number(builder, "plants", 0, 0, 1024, 64, value -> settings.plants = value,
                    () -> settings.plants)))
            .addOptionGroup(builder.createOptionGroup()
                .addOption(flag(builder, "measure", false, value -> settings.measure = value, () -> settings.measure))
                .addOption(flag(builder, "show", false, value -> settings.show = value, () -> settings.show))));
    }

    private static OptionBuilder flag(ConfigBuilder builder, String key, boolean fallback, Consumer<Boolean> save,
                                      Supplier<Boolean> load) {
        return builder.createBooleanOption(Identifier.fromNamespaceAndPath(ID, key))
            .setName(Component.translatable("horizoncache." + key))
            .setTooltip(Component.translatable("horizoncache." + key + ".tooltip"))
            .setStorageHandler(HorizonCache.SETTINGS::save)
            .setDefaultValue(fallback)
            .setBinding(save, load);
    }

    private static OptionBuilder refresh(ConfigBuilder builder, Settings settings) {
        ControlValueFormatter formatter = step -> {
            int hundredths = Settings.REFRESH[step];
            return hundredths == 0 ? Component.translatable("horizoncache.refresh.auto")
                : hundredths <= 100 ? Component.translatable("horizoncache.refresh.fast", 100 / hundredths)
                : Component.translatable("horizoncache.refresh.slow", hundredths / 100);
        };
        return builder.createIntegerOption(Identifier.fromNamespaceAndPath(ID, "refresh"))
            .setName(Component.translatable("horizoncache.refresh"))
            .setTooltip(Component.translatable("horizoncache.refresh.tooltip"))
            .setStorageHandler(HorizonCache.SETTINGS::save)
            .setDefaultValue(0)
            .setRange(new Range(0, Settings.REFRESH.length - 1, 1))
            .setValueFormatter(formatter)
            .setBinding(step -> settings.refresh = Settings.REFRESH[step], () -> Settings.refreshStep(settings.refresh));
    }

    private static OptionBuilder number(ConfigBuilder builder, String key, int fallback, int low, int high, int step,
                                        Consumer<Integer> save, Supplier<Integer> load) {
        ControlValueFormatter formatter = value -> value == 0
            ? Component.translatable("horizoncache." + key + ".zero")
            : Component.translatable("horizoncache." + key + ".value",
                key.equals("interval") ? Settings.seconds(value) : value);
        return builder.createIntegerOption(Identifier.fromNamespaceAndPath(ID, key))
            .setName(Component.translatable("horizoncache." + key))
            .setTooltip(Component.translatable("horizoncache." + key + ".tooltip"))
            .setStorageHandler(HorizonCache.SETTINGS::save)
            .setDefaultValue(fallback)
            .setRange(new Range(low, high, step))
            .setValueFormatter(formatter)
            .setBinding(save, load);
    }
}
