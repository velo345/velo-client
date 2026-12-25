package net.veloclient.legacy.waypoint;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** One waypoint, as the modern client stores it. Keeps its JSON object, so fields this version doesn't know survive. */
public final class Waypoint {

	public String id = java.util.UUID.randomUUID().toString();
	public String name = "Waypoint";
	public String world = "";
	public String dimension = "minecraft:overworld";
	public double x;
	public double y;
	public double z;
	public int color = 0xFF0090FF;
	/** A modern icon key: kept as it is (1.8 draws a plain marker). */
	public String icon = "none";
	public boolean enabled = true;
	public boolean death;
	public long created = System.currentTimeMillis();
	private final JsonObject json;

	public Waypoint() {
		json = new JsonObject();
	}

	Waypoint(JsonObject o) {
		json = o;
		id = str(o, "id", id);
		name = str(o, "name", name);
		world = str(o, "world", world);
		dimension = str(o, "dimension", dimension);
		icon = str(o, "icon", icon);
		x = num(o, "x");
		y = num(o, "y");
		z = num(o, "z");
		color = o.has("color") ? (int) o.get("color").getAsLong() : color;
		enabled = !o.has("enabled") || o.get("enabled").getAsBoolean();
		death = o.has("death") && o.get("death").getAsBoolean();
		created = o.has("created") ? o.get("created").getAsLong() : 0L;
	}

	private static String str(JsonObject o, String key, String fallback) {
		JsonElement e = o.get(key);
		return e == null || e.isJsonNull() ? fallback : e.getAsString();
	}

	private static double num(JsonObject o, String key) {
		JsonElement e = o.get(key);
		return e == null || e.isJsonNull() ? 0 : e.getAsDouble();
	}

	JsonObject toJson() {
		json.addProperty("id", id);
		json.addProperty("name", name);
		json.addProperty("world", world);
		json.addProperty("dimension", dimension);
		json.addProperty("x", x);
		json.addProperty("y", y);
		json.addProperty("z", z);
		json.addProperty("color", color);
		json.addProperty("icon", icon);
		json.addProperty("enabled", enabled);
		json.addProperty("death", death);
		json.addProperty("created", created);
		return json;
	}

	public int blockX() {
		return (int) Math.floor(x);
	}

	public int blockY() {
		return (int) Math.floor(y);
	}

	public int blockZ() {
		return (int) Math.floor(z);
	}
}
