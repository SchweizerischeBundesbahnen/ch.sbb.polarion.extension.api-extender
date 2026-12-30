package ch.sbb.polarion.extension.api_extender.settings;

import ch.sbb.polarion.extension.generic.settings.SettingsModel;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/**
 * Which of its optional additions the extension shows in the Polarion UI, per scope. Each one is off until an administrator
 * switches it on, so a missing entry means off.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = false)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class AppearanceSettingsModel extends SettingsModel {

    private static final String PAGE_BREAK_PAPER_SIZE = "PAGE BREAK PAPER SIZE";

    /** The "Paper Size" submenu of a page break in the LiveDoc editor. It does not affect the sizes which documents already have. */
    private boolean pageBreakPaperSize;

    @Override
    protected String serializeModelData() {
        return serializeEntry(PAGE_BREAK_PAPER_SIZE, pageBreakPaperSize);
    }

    @Override
    protected void deserializeModelData(String serializedString) {
        pageBreakPaperSize = Boolean.parseBoolean(deserializeEntry(PAGE_BREAK_PAPER_SIZE, serializedString));
    }
}
