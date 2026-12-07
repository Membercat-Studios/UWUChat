package basementhost.randomchad.listener;

import basementhost.randomchad.manager.PlayerAccessManager;
import basementhost.randomchad.manager.PlayerDialogueManager;
import basementhost.randomchad.manager.PlayerStateManager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerJoinEvent;

import java.util.UUID;

public final class PlayerSessionListener implements Listener {
	private final PlayerAccessManager access;
	private final PlayerDialogueManager dialogues;
	private final PlayerStateManager state;

	public PlayerSessionListener(PlayerAccessManager access, PlayerDialogueManager dialogues, PlayerStateManager state) {
		this.access = access;
		this.dialogues = dialogues;
		this.state = state;
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onJoin(PlayerJoinEvent event) {
		state.join(event.getPlayer().getUniqueId());
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onQuit(PlayerQuitEvent event) {
		UUID playerId = event.getPlayer().getUniqueId();
		access.remove(playerId);
		dialogues.invalidate(playerId);
		state.leave(playerId);
	}
}
