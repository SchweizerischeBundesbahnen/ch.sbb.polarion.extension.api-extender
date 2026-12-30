package ch.sbb.polarion.extension.api_extender.settings;

import ch.sbb.polarion.extension.generic.settings.GenericNamedSettings;
import ch.sbb.polarion.extension.generic.settings.SettingsService;
import org.jetbrains.annotations.NotNull;

/**
 * One setting named {@code Default} per scope. A project without its own setting inherits the one of the repository,
 * which {@link GenericNamedSettings} falls back to.
 */
public class AppearanceSettings extends GenericNamedSettings<AppearanceSettingsModel> {
    public static final String FEATURE_NAME = "appearance";

    public AppearanceSettings() {
        super(FEATURE_NAME);
    }

    public AppearanceSettings(SettingsService settingsService) {
        super(FEATURE_NAME, settingsService);
    }

    @Override
    public @NotNull AppearanceSettingsModel defaultValues() {
        return new AppearanceSettingsModel();
    }

}
