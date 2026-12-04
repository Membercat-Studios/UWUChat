package basementhost.randomchad.listener;

import basementhost.randomchad.manager.PlayerMenuManager;
import basementhost.randomchad.model.PlayerMenuHolder;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;

public final class PlayerMenuListener implements Listener {
	private final PlayerMenuManager menus;

	public PlayerMenuListener(PlayerMenuManager menus) {
		this.menus = menus;
	}

	@EventHandler(priority = EventPriority.HIGHEST)
	public void onClick(InventoryClickEvent event) {
		Inventory top = event.getView().getTopInventory();
		if (!(top.getHolder(false) instanceof PlayerMenuHolder menu)) {
			return;
		}
		boolean wasCancelled = event.isCancelled();
		event.setCancelled(true);
		if (!wasCancelled && event.getWhoClicked() instanceof Player player
				&& (event.getClick() == ClickType.LEFT || event.getClick() == ClickType.RIGHT)
				&& event.getRawSlot() >= 0 && event.getRawSlot() < top.getSize()) {
			menus.click(player, menu, event.getRawSlot());
		}
	}

	@EventHandler(priority = EventPriority.HIGHEST)
	public void onDrag(InventoryDragEvent event) {
		if (event.getView().getTopInventory().getHolder(false) instanceof PlayerMenuHolder) {
			event.setCancelled(true);
		}
	}
}
