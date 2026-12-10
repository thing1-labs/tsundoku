package org.booklore.tsundoku.integration;

import org.booklore.model.entity.UserSettingEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

/**
 * The language each requester chose on the discovery pages (hl-67n.25), for the queue feed (hl-67n.107). Read as
 * plain rows: the feed is built outside a transaction, where the user entity's settings cannot be loaded lazily.
 */
public interface RequesterLanguages extends Repository<UserSettingEntity, Long> {

    interface Row {
        Long getUserId();

        String getSettingValue();
    }

    @Query("SELECT s.userId AS userId, s.settingValue AS settingValue FROM UserSettingEntity s "
            + "WHERE s.settingKey = 'tsundokuLanguage' AND s.userId IN :userIds")
    List<Row> of(@Param("userIds") Collection<Long> userIds);
}
