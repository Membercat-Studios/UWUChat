package basementhost.randomchad.service;

import basementhost.randomchad.model.PlayerPreferences;
import org.bukkit.configuration.InvalidConfigurationException;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

public interface PlayerDataStore {
	Map<UUID, PlayerPreferences> load() throws IOException, InvalidConfigurationException;

	void save(Map<UUID, PlayerPreferences> snapshot) throws IOException;
}
