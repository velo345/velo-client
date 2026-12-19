package net.veloclient.bridge.internal;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

/**
 * Wild Velo pets roaming the world: each habitat names a pet, a centre, a radius, how many and how they move. Velo
 * players' clients draw and animate them themselves (they walk, swim or fly around and do a trick when right-clicked) -
 * no entities, nothing for the server to tick. Sent on join and on world change, for the player's world only.
 *
 * <pre>
 * wild-pets:
 *   lagoon_sharks:
 *     world: world
 *     pet: shark
 *     center: [-260, 98, 230]   # walk: the ground height, swim: the water surface, fly: the ground below
 *     radius: 18
 *     count: 2
 *     mode: swim                # walk | swim | fly | float
 * </pre>
 */
public final class WildPets {

	private WildPets() {
	}

	public static void send(Player player, ConfigurationSection section) {
		JsonObject m = Protocol.message("wild_pets");
		JsonArray list = new JsonArray();
		if (section != null) {
			String world = player.getWorld().getName();
			for (String id : section.getKeys(false)) {
				ConfigurationSection h = section.getConfigurationSection(id);
				if (h == null || !h.getBoolean("enabled", true) || !world.equals(h.getString("world", "world"))) {
					continue;
				}
				var c = h.getDoubleList("center");
				if (c.size() < 3) {
					continue;
				}
				JsonObject o = new JsonObject();
				o.addProperty("pet", h.getString("pet", "fox"));
				o.addProperty("x", c.get(0));
				o.addProperty("y", c.get(1));
				o.addProperty("z", c.get(2));
				o.addProperty("r", h.getDouble("radius", 10));
				o.addProperty("n", Math.max(1, Math.min(8, h.getInt("count", 2))));
				o.addProperty("mode", h.getString("mode", "walk"));
				list.add(o);
			}
		}
		m.add("habitats", list);
		Protocol.send(player, m);
	}
}
