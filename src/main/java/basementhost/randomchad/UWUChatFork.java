package basementhost.randomchad;

import basementhost.randomchad.command.UWUChatCommand;
import basementhost.randomchad.lang.LanguageManager;
import basementhost.randomchad.listener.ChatListener;
import basementhost.randomchad.listener.PlayerMenuListener;
import basementhost.randomchad.listener.PlayerSessionListener;
import basementhost.randomchad.manager.ConfigSyncManager;
import basementhost.randomchad.manager.PlayerAccessManager;
import basementhost.randomchad.manager.PlayerDialogueManager;
import basementhost.randomchad.manager.PlayerMenuManager;
import basementhost.randomchad.manager.PlayerStateManager;
import basementhost.randomchad.manager.RewardManager;
import basementhost.randomchad.manager.SettingsManager;
import basementhost.randomchad.model.RuntimeSnapshot;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.logging.Level;

public final class UWUChatFork extends JavaPlugin {
	private SettingsManager settingsManager;
	private ConfigSyncManager configSync;
	private LanguageManager languageManager;
	private PlayerStateManager playerStateManager;
	private PlayerAccessManager playerAccessManager;
	private PlayerMenuManager playerMenuManager;
	private PlayerDialogueManager playerDialogueManager;
	private RewardManager rewardManager;
	private ChatListener chatListener;

	@Override
	public void onEnable() {
		try {
			// Create defaults only when resources files are not generated
			saveDefaultConfig();
			settingsManager = new SettingsManager(this);
			languageManager = new LanguageManager(this);
			if (!reloadPluginSettings()) {
				return;
			}
			RuntimeSnapshot local = settingsManager.snapshot();
			if (local.settings().mariaDb() != null && local.settings().mariaDb().syncEnabled()) {
				configSync = new ConfigSyncManager(this, local);
				applySettings(configSync.restore());
			}
			playerStateManager = new PlayerStateManager(this, settingsManager.snapshot().settings());
			playerAccessManager = new PlayerAccessManager(this);
			rewardManager = new RewardManager(this);
			chatListener = new ChatListener(this);
			registerCommands();
			getServer().getPluginManager().registerEvents(chatListener, this);
			getServer().getPluginManager().registerEvents(new PlayerMenuListener(playerMenuManager), this);
			getServer().getPluginManager().registerEvents(new PlayerSessionListener(playerAccessManager, playerDialogueManager, playerStateManager), this);
			if (local.settings().mariaDb() != null) {
				getServer().getOnlinePlayers().forEach(player -> playerStateManager.join(player.getUniqueId()));
			}
			if (configSync != null) {
				configSync.start();
			}
			getLogger().info("Player preferences use " + playerStateManager.mode().fileName() + ".");
			getComponentLogger().info(languageManager.getMessage("plugin.enabled"));
			// link with other "Chad" series plugin (more to come)
			if (getServer().getPluginManager().getPlugin("Chadchat") != null) {
				getLogger().info("Chadchat detected: moderation sees transformed text; plain-text rebuilding removes colors. "
						+ "Rewards are skipped when it takes over a cancelled chat event.");
			}
		} catch (IOException | InvalidConfigurationException | RuntimeException exception) {
			getLogger().log(Level.SEVERE, "UWUChat could not start. Existing configuration and player files were not replaced.", exception);
			getServer().getPluginManager().disablePlugin(this);
		}
	}

	@Override
	public void onDisable() {
		if (configSync != null) {
			configSync.close();
		}
		if (playerMenuManager != null) {
			playerMenuManager.closeOpenMenus();
		}
		if (playerDialogueManager != null) {
			playerDialogueManager.invalidateAll();
		}
		if (chatListener != null) {
			chatListener.clear();
		}
		if (playerAccessManager != null) {
			playerAccessManager.clear();
		}
		if (rewardManager != null) {
			rewardManager.clear();
		}
		if (playerStateManager != null) {
			playerStateManager.close();
		}
		if (languageManager != null && settingsManager != null && settingsManager.snapshot() != null) {
			getComponentLogger().info(languageManager.getMessage("plugin.disabled"));
		}
	}

	private void registerCommands() {
		PluginCommand root = Objects.requireNonNull(getCommand("uwuchat"), "Missing uwuchat in plugin.yml");
		playerMenuManager = new PlayerMenuManager(this, root);
		playerDialogueManager = new PlayerDialogueManager(this, root);
		UWUChatCommand handler = new UWUChatCommand(this, playerMenuManager, playerDialogueManager);
		for (String name : List.of("uwuchat", "uwuchattoggle", "uwuchatreload")) {
			PluginCommand command = Objects.requireNonNull(getCommand(name), "Missing command in plugin.yml: " + name);
			command.setExecutor(handler);
			command.setTabCompleter(handler);
		}
	}

	public boolean reloadPluginSettings() throws IOException, InvalidConfigurationException {
		RuntimeSnapshot prepared = settingsManager.prepare(languageManager);
		RuntimeSnapshot current = settingsManager.snapshot();
		if (current != null && (prepared.settings().storageMode() != current.settings().storageMode()
				|| !Objects.equals(prepared.settings().mariaDb(), current.settings().mariaDb()))) {
			throw new IllegalArgumentException("Changing storage mode, MariaDB connection or config-sync settings requires a restart.");
		}
		return applySettings(configSync == null ? prepared : configSync.reloadLocal(prepared));
	}

	public boolean applySettings(RuntimeSnapshot prepared) {
		settingsManager.publish(prepared);
		if (playerDialogueManager != null) {
			playerDialogueManager.invalidateAll();
		}
		if (playerMenuManager != null) {
			playerMenuManager.closeOpenMenus();
		}
		if (playerStateManager != null) {
			playerStateManager.setPersistenceEnabled(prepared.settings().persistPlayers());
		}
		if (!prepared.settings().enabled()) {
			getComponentLogger().warn(languageManager.getMessage("plugin.disabled-by-config"));
			getServer().getPluginManager().disablePlugin(this);
			return false;
		}
		if (prepared.settings().debug()) {
			getLogger().info("Published settings and language revision " + prepared.revision() + ".");
		}
		return true;
	}

	public SettingsManager getSettingsManager() {
		return settingsManager;
	}

	public ConfigSyncManager getConfigSync() {
		return configSync;
	}

	public LanguageManager getLanguageManager() {
		return languageManager;
	}

	public PlayerStateManager getPlayerStateManager() {
		return playerStateManager;
	}

	public PlayerAccessManager getPlayerAccessManager() {
		return playerAccessManager;
	}

	public RewardManager getRewardManager() {
		return rewardManager;
	}
}
