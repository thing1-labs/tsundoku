package org.booklore.tsundoku.version;

import lombok.RequiredArgsConstructor;
import org.booklore.model.enums.AuditAction;
import org.booklore.service.audit.AuditService;
import org.booklore.tsundoku.state.TsundokuState;
import org.springframework.stereotype.Service;

/**
 * Whether Tsundoku asks GitHub for its newest release (hl-67n.119). On unless an admin turns it off: an install that
 * wants no outside calls can, and then the version service makes none.
 */
@Service
@RequiredArgsConstructor
public class UpdateCheck {

    static final String ENABLED = "update_check.enabled";

    private final TsundokuState state;
    private final AuditService audit;

    public boolean enabled() {
        return state.get(ENABLED).map(Boolean::parseBoolean).orElse(true);
    }

    public boolean setEnabled(boolean enabled) {
        state.set(ENABLED, Boolean.toString(enabled));
        audit.log(AuditAction.SETTINGS_UPDATED, "UpdateCheck", null, "Update check " + (enabled ? "on" : "off"));
        return enabled;
    }
}
