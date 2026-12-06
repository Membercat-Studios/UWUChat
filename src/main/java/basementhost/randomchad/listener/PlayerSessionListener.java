package basementhost.randomchad.listener;

import basementhost.randomchad.manager.PlayerAccessManager;
import basementhost.randomchad.manager.PlayerDialogueManager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.UUID;

public final class PlayerSessionListener implements Listener {
	private final PlayerAccessManager access;
	private final PlayerDialogueManager dialogues;

	public PlayerSessionListener(PlayerAccessManager access, PlayerDialogueManager dialogues) {
		this.access = access;
		this.dialogues = dialogues;
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onQuit(PlayerQuitEvent event) {
		UUID playerId = event.getPlayer().getUniqueId();
		access.remove(playerId);
		dialogues.invalidate(playerId);
	}
}
