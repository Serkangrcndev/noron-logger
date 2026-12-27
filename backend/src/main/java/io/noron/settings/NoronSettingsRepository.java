package io.noron.settings;

import org.springframework.data.jpa.repository.JpaRepository;

public interface NoronSettingsRepository extends JpaRepository<NoronSettingsEntity, Short> {
}
