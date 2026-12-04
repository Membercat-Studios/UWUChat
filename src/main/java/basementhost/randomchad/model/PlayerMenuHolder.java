package basementhost.randomchad.model;

import net.kyori.adventure.text.Component;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

public final class PlayerMenuHolder implements InventoryHolder {
	private final Inventory inventory;
	private final UUID ownerId;
	private final Map<Integer, Consumer<Player>> actions = new HashMap<>();

	public PlayerMenuHolder(Server server, UUID ownerId, int size, Component title) {
		this.ownerId = ownerId;
		inventory = server.createInventory(this, size, title);
	}

	public boolean isOwner(Player player) {
		return ownerId.equals(player.getUniqueId());
	}

	public void setItem(int slot, ItemStack item, Consumer<Player> action) {
		inventory.setItem(slot, item);
		if (action != null) {
			actions.put(slot, action);
		}
	}

	public Consumer<Player> actionAt(int slot) {
		return actions.get(slot);
	}

	@Override
	public Inventory getInventory() {
		return inventory;
	}
}
