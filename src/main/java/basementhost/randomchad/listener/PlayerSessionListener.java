package basementhost.randomchad.listener;

import basementhost.randomchad.manager.PlayerAccessManager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

public final class PlayerSessionListener implements Listener {
	private final PlayerAccessManager access;

	public PlayerSessionListener(PlayerAccessManager access) {
		this.access = access;
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onQuit(PlayerQuitEvent event) {
		access.remove(event.getPlayer().getUniqueId());
	}
}
