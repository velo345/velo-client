package net.veloclient.velo.client.voice;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.veloclient.velo.client.gui.PlayerHeads;
import net.veloclient.velo.client.pvp.NameTagLines;
import net.veloclient.velo.client.pvp.PvpCompat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Where party voice shows in the game: a glyph above the head of party members (speaking, muted, deafened, no mic),
 * the same glyph after their name in the tab list, and the speaking list on the HUD (heads with a green ring).
 */
public final class VoiceIndicators {

	public static final String SPEAKING = "";
	public static final String MUTED = "";
	public static final String DEAFENED = "";
	public static final String NO_MIC = "";
	public static final String LIVE = "";

	private static Style glyphStyle;
	private static Map<String, String> nameToUuid = Map.of();
	private static long namesAt;

	private VoiceIndicators() {
	}

	public static void register() {
		NameTagLines.register(-10, VoiceIndicators::aboveHead);
		HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, Identifier.of("velo-client", "voice_speaking"),
				(context, tickCounter) -> drawHud(context));
	}

	/** The glyph for a party member right now (null = nothing to show). */
	public static String glyphOf(String uuid) {
		if (uuid == null || VoiceChat.link() == VoiceChat.Link.OFF) {
			return null;
		}
		if (VoiceState.isSpeaking(uuid)) {
			return SPEAKING;
		}
		return switch (VoiceState.state(uuid)) {
			case MUTED -> MUTED;
			case DEAFENED -> DEAFENED;
			case NO_MIC -> NO_MIC;
			default -> null;
		};
	}

	public static Text glyph(String glyph) {
		if (glyphStyle == null) {
			Identifier fontId = Identifier.of("velo-client", "voice");
			//? if <26.1 {
			glyphStyle = Style.EMPTY.withFont(new net.minecraft.text.StyleSpriteSource.Font(fontId));
			//?} else {
			/*glyphStyle = Style.EMPTY.withFont(new net.minecraft.network.chat.FontDescription.Resource(fontId));
			*///?}
		}
		return Text.literal(glyph).setStyle(glyphStyle);
	}

	private static Object aboveHead(int entityId, boolean hasScoreLine) {
		if (VoiceChat.link() == VoiceChat.Link.OFF) {
			return null;
		}
		var entity = PvpCompat.entityById(entityId);
		if (entity == null || !PvpCompat.isPlayer(entity)) {
			return null;
		}
		java.util.UUID id = PvpCompat.uuid(entity);
		String uuid = id == null ? null : id.toString().replace("-", "");
		if (uuid == null || VoiceGame.member(uuid) == null) {
			uuid = names().get(PvpCompat.name(entity).toLowerCase(Locale.ROOT));
		}
		String glyph = glyphOf(uuid);
		// full-bright and see-through: readable at night and behind blocks
		return glyph == null ? null : NameTagLines.bright(glyph(glyph));
	}

	/** Party member names (lower case) to uuids, refreshed twice a second. */
	private static Map<String, String> names() {
		long now = System.currentTimeMillis();
		if (now - namesAt > 500) {
			namesAt = now;
			Map<String, String> map = new HashMap<>();
			JsonObject party = VoiceGame.party();
			if (party != null && party.has("members") && party.get("members").isJsonArray()) {
				for (JsonElement e : party.getAsJsonArray("members")) {
					if (!e.isJsonObject()) {
						continue;
					}
					JsonObject m = e.getAsJsonObject();
					if (m.has("uuid") && m.has("name") && !m.get("name").isJsonNull()) {
						map.put(m.get("name").getAsString().toLowerCase(Locale.ROOT), m.get("uuid").getAsString().replace("-", "").toLowerCase(Locale.ROOT));
					}
				}
			}
			nameToUuid = map;
		}
		return nameToUuid;
	}

	/** The party member a tab row belongs to (its text contains the member name as a whole word), or null. */
	private static String uuidInRow(String plain) {
		Map<String, String> names = names();
		if (names.isEmpty() || plain == null) {
			return null;
		}
		String lower = plain.toLowerCase(Locale.ROOT);
		for (Map.Entry<String, String> e : names.entrySet()) {
			int at = lower.indexOf(e.getKey());
			while (at >= 0) {
				int end = at + e.getKey().length();
				boolean before = at == 0 || !isNameChar(lower.charAt(at - 1));
				boolean after = end >= lower.length() || !isNameChar(lower.charAt(end));
				if (before && after) {
					return e.getValue();
				}
				at = lower.indexOf(e.getKey(), at + 1);
			}
		}
		return null;
	}

	private static boolean isNameChar(char c) {
		return Character.isLetterOrDigit(c) || c == '_';
	}

	/** Tab list (PlayerListHudMixin): the voice glyph right after the drawn name, if it still fits before the score. */
	public static void tabRow(DrawContext context, TextRenderer textRenderer, Text name, int nameX, int y, int room) {
		if (VoiceChat.link() == VoiceChat.Link.OFF) {
			return;
		}
		String glyph = glyphOf(uuidInRow(name.getString()));
		if (glyph == null) {
			return;
		}
		int width = textRenderer.getWidth(name);
		int x = nameX + (room == Integer.MAX_VALUE ? width : Math.min(width, room)) + 2;
		if (room != Integer.MAX_VALUE && x + 8 > nameX + room) {
			return;
		}
		context.drawTextWithShadow(textRenderer, glyph(glyph), x, y, 0xFFFFFFFF);
	}

	/** Who is talking, on the left of the HUD: head with a green ring and the name; your own muted/deafened state too. */
	private static void drawHud(DrawContext context) {
		VoiceConfig c = VoiceConfig.get();
		VoiceChat.Link link = VoiceChat.link();
		if (!c.hudList || link == VoiceChat.Link.OFF) {
			return;
		}
		MinecraftClient client = MinecraftClient.getInstance();
		TextRenderer textRenderer = client.textRenderer;
		List<String[]> rows = new ArrayList<>();
		String self = VoiceChat.selfUuid();
		if (self != null && VoiceState.isSpeaking(self)) {
			rows.add(new String[] {self, PvpCompat.localPlayer() == null ? "You" : PvpCompat.name(PvpCompat.localPlayer())});
		}
		for (Map.Entry<String, String> e : names().entrySet()) {
			if (!e.getValue().equals(self) && VoiceState.isSpeaking(e.getValue())) {
				rows.add(new String[] {e.getValue(), VoiceGame.nameOf(e.getValue()) == null ? e.getKey() : VoiceGame.nameOf(e.getValue())});
			}
		}
		String own = self == null ? null : switch (VoiceState.state(self)) {
			case MUTED -> MUTED;
			case DEAFENED -> DEAFENED;
			case NO_MIC -> NO_MIC;
			default -> null;
		};
		if (rows.isEmpty() && own == null) {
			return;
		}
		int x = 6;
		int y = context.getScaledWindowHeight() / 3;
		if (own != null) {
			context.drawTextWithShadow(textRenderer, glyph(own), x + 3, y + 2, 0xFFFFFFFF);
			y += 14;
		}
		for (String[] row : rows) {
			context.fill(x, y, x + 14, y + 14, VoiceState.GREEN);
			PlayerHeads.draw(context, row[0], row[1], x + 1, y + 1, 12);
			context.drawTextWithShadow(textRenderer, Text.literal(row[1]), x + 18, y + 3, 0xFFFFFFFF);
			y += 16;
		}
	}
}
