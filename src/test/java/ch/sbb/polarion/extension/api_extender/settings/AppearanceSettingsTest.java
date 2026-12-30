package ch.sbb.polarion.extension.api_extender.settings;

import ch.sbb.polarion.extension.generic.context.CurrentContextConfig;
import ch.sbb.polarion.extension.generic.context.CurrentContextExtension;
import ch.sbb.polarion.extension.generic.settings.SettingsService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

@ExtendWith(CurrentContextExtension.class)
@CurrentContextConfig("api-extender")
class AppearanceSettingsTest {

    @Test
    void everythingIsOffByDefault() {
        AppearanceSettings settings = new AppearanceSettings(mock(SettingsService.class));

        assertEquals("appearance", settings.getFeatureName());
        assertFalse(settings.defaultValues().isPageBreakPaperSize());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void survivesSerialization(boolean enabled) {
        AppearanceSettingsModel read = new AppearanceSettingsModel(!enabled);

        read.deserialize(new AppearanceSettingsModel(enabled).serialize());

        assertEquals(enabled, read.isPageBreakPaperSize());
    }

    @Test
    void aMissingEntryMeansOff() {
        AppearanceSettingsModel read = new AppearanceSettingsModel(true);

        read.deserialize("-----BEGIN NAME-----\nDefault\n-----END NAME-----\n");

        assertFalse(read.isPageBreakPaperSize());
    }
}
