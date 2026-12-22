package net.veloclient.bot;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.events.interaction.command.CommandAutoCompleteInteractionEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.interaction.command.UserContextInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.interactions.InteractionHook;
import net.dv8tion.jda.api.interactions.commands.Command;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.CommandData;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.interactions.commands.build.SubcommandData;
import net.dv8tion.jda.api.interactions.components.ActionRow;
import net.dv8tion.jda.api.interactions.components.buttons.Button;
import net.dv8tion.jda.api.utils.FileUpload;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * {@code /staff ...}: the team looks players up by Discord account or Minecraft name and acts on them. Who may do what
 * comes from the staff roles ({@code /setup staff-role}):
 * <ul>
 * <li><b>helper</b> - {@code whois}: who a Discord member is in Minecraft (and back), online, linked since</li>
 * <li><b>mod</b> - everything about the player ({@code profile}, {@code cosmetics}, {@code bugreport}) and {@code ban} / {@code unban}</li>
 * <li><b>admin</b> - {@code refund}: coins, cosmetics, Velo+ days, the OG badge (give or take back)</li>
 * </ul>
 * Answers are only visible to the staff member and delete themselves after {@code staffReplySeconds}. Every use - also
 * lookups, refused attempts and failures - is posted to the staff log channel ({@code staffLogChannelId}).
 */
final class StaffCommands {

	static final String BUTTON = "staff:";

	private static final int RED = 0xFF4D4D;
	private static final int GOLD = 0xF5B841;
	private static final int GREEN = 0x3BA55D;
	private static final int BLUE = 0x5865F2;
	private static final int GREY = 0x4F545C;
	private static final int PURPLE = 0x9B59B6;
	private static final long FOREVER_FROM = 7258118400000L;
	private static final SecureRandom RANDOM = new SecureRandom();

	private final BotConfig config;
	private final ServerApi server;
	/** Bans and refunds wait for the Confirm button: id to the action. */
	private final Map<String, Pending> pending = new ConcurrentHashMap<>();

	private record Pending(String staffId, long at, String kind, Target target, JsonObject request, String summary) {
	}

	/** The player a command is about: a Discord member, or a Minecraft name / UUID. */
	private record Target(String discordId, String ign) {
		String label() {
			return discordId != null ? "<@" + discordId + ">" : "`" + ign + "`";
		}
	}

	StaffCommands(BotConfig config, ServerApi server) {
		this.config = config;
		this.server = server;
	}

	// ---- Command definitions ----

	static List<CommandData> commands() {
		OptionData user = new OptionData(OptionType.USER, "user", "The Discord member (must be linked)", false);
		OptionData ign = new OptionData(OptionType.STRING, "ign", "...or their Minecraft name / UUID", false);
		OptionData services = new OptionData(OptionType.STRING, "services", "What they can't use any more", true)
				.addChoice("⛔ Everything", "all").addChoice("🌐 Velo network (signs them out)", "network").addChoice("💬 Friends & messages", "friends")
				.addChoice("🧥 Custom cloaks", "capes").addChoice("🎉 Parties", "parties").addChoice("🎙️ Voice chat", "voice");
		OptionData duration = new OptionData(OptionType.STRING, "duration", "How long", true).addChoice("1 day", "1").addChoice("3 days", "3")
				.addChoice("7 days", "7").addChoice("14 days", "14").addChoice("30 days", "30").addChoice("90 days", "90").addChoice("Permanent", "0");
		OptionData kind = new OptionData(OptionType.STRING, "type", "What to refund", true).addChoice("🪙 Velo Coins", "coins")
				.addChoice("🎨 Cosmetic", "item").addChoice("⭐ Velo+ days", "plus").addChoice("🏅 OG badge", "og").addChoice("🎥 Creator badge", "creator")
						.addChoice("🍀 LuckySMP badge", "luckysmp").addChoice("🐉 MythicEmpire badge", "mythicempire");
		return List.of(
				Commands.slash("staff", "Velo staff tools - only you see the answers").addSubcommands(
						new SubcommandData("whois", "Helper+: which Minecraft account a member is (or which Discord a player is)").addOptions(user, ign),
						new SubcommandData("profile", "Mod+: everything about a player - Velo+, coins, cosmetics, badges, bans").addOptions(user, ign),
						new SubcommandData("cosmetics", "Mod+: every cosmetic a player owns").addOptions(user, ign),
						new SubcommandData("bugreport", "Mod+: the player's newest bug report in full - specs, mods, log").addOptions(user, ign,
								new OptionData(OptionType.BOOLEAN, "crashes", "Include automatic crash reports (default: no)", false)),
						new SubcommandData("ban", "Mod+: ban a player from Velo services").addOptions(services, duration,
								new OptionData(OptionType.STRING, "reason", "Why (shown in the log)", true).setMaxLength(300), user, ign),
						new SubcommandData("unban", "Mod+: lift a player's ban").addOptions(
								new OptionData(OptionType.STRING, "reason", "Why (shown in the log)", true).setMaxLength(300), user, ign),
						new SubcommandData("refund", "Admin+: give back (or take) coins, a cosmetic, Velo+ days or the OG badge").addOptions(kind,
								new OptionData(OptionType.STRING, "reason", "Why - ticket number, what went wrong (shown in the log)", true).setMaxLength(300),
								new OptionData(OptionType.STRING, "amount", "Coins, days, or the cosmetic (type to search) - not needed for the OG badge", false, true),
								user, ign,
								new OptionData(OptionType.BOOLEAN, "take", "Take it away instead of giving it (default: give)", false))),
				Commands.user("Velo: who is this?"));
	}

	// ---- Levels ----

	/** -1 none, 0 helper, 1 mod, 2 admin, 3 manager (also Discord admins and Manage Server). */
	private int level(Member member) {
		if (member == null) {
			return -1;
		}
		if (member.hasPermission(Permission.ADMINISTRATOR) || member.hasPermission(Permission.MANAGE_SERVER)) {
			return 3;
		}
		int best = -1;
		for (Role role : member.getRoles()) {
			String lvl = config.staffRoles.get(role.getId());
			if (lvl != null) {
				best = Math.max(best, StaffSync.rank(lvl));
			}
		}
		return best;
	}

	private static String levelName(int level) {
		return switch (level) {
			case 0 -> "Helper";
			case 1 -> "Mod";
			case 2 -> "Admin";
			case 3 -> "Manager";
			default -> "Member";
		};
	}

	private static int needed(String sub) {
		return switch (sub) {
			case "whois" -> 0;
			case "refund" -> 2;
			default -> 1;
		};
	}

	// ---- Slash commands ----

	void command(SlashCommandInteractionEvent event, String sub) {
		Member me = event.getMember();
		int lvl = level(me);
		if (lvl < needed(sub)) {
			event.reply(lvl < 0 ? "🔒 These commands are for the Velo staff team." : "🔒 `/staff " + sub + "` needs **" + levelName(needed(sub))
					+ "** or higher - you're " + levelName(lvl) + ".").setEphemeral(true).queue(m -> m.deleteOriginal().queueAfter(20, TimeUnit.SECONDS));
			log(new EmbedBuilder().setColor(GREY).setTitle("🔒 Refused · /staff " + sub).setDescription(staff(me, lvl) + " tried it without the rank for it."));
			return;
		}
		Target target = target(event.getOption("user"), event.getOption("ign"));
		if (target == null) {
			event.reply("Tell me who: pick a `user` or type an `ign`.").setEphemeral(true).queue(m -> m.deleteOriginal().queueAfter(20, TimeUnit.SECONDS));
			return;
		}
		event.deferReply(true).queue();
		InteractionHook hook = event.getHook();
		Thread.ofVirtual().start(() -> {
			try {
				switch (sub) {
					case "whois" -> whois(hook, me, lvl, target);
					case "profile" -> profile(hook, me, lvl, target);
					case "cosmetics" -> cosmetics(hook, me, lvl, target);
					case "bugreport" -> bugReport(hook, me, lvl, target, bool(event.getOption("crashes")));
					case "ban" -> askBan(hook, me, target, event.getOption("services").getAsString(), Integer.parseInt(event.getOption("duration").getAsString()),
							event.getOption("reason").getAsString());
					case "unban" -> askUnban(hook, me, target, event.getOption("reason").getAsString());
					case "refund" -> askRefund(hook, me, target, event.getOption("type").getAsString(),
							event.getOption("amount") == null ? null : event.getOption("amount").getAsString(), bool(event.getOption("take")),
							event.getOption("reason").getAsString());
					default -> answer(hook, error("Unknown command"));
				}
			} catch (ServerApi.ApiException e) {
				answer(hook, error(e.getMessage()));
				log(new EmbedBuilder().setColor(GREY).setTitle("⚠️ Failed · /staff " + sub).setDescription(staff(me, lvl) + " → " + target.label())
						.addField("Server said", clip(e.getMessage(), 1000), false));
			} catch (RuntimeException e) {
				e.printStackTrace();
				answer(hook, error("Something went wrong: " + e.getMessage()));
			}
		});
	}

	/** Right-click a member > Apps > "Velo: who is this?" - the same as /staff whois. */
	void context(UserContextInteractionEvent event) {
		Member me = event.getMember();
		int lvl = level(me);
		if (lvl < 0) {
			event.reply("🔒 This is for the Velo staff team.").setEphemeral(true).queue(m -> m.deleteOriginal().queueAfter(20, TimeUnit.SECONDS));
			return;
		}
		event.deferReply(true).queue();
		Target target = new Target(event.getTarget().getId(), null);
		Thread.ofVirtual().start(() -> {
			try {
				if (lvl >= 1) {
					profile(event.getHook(), me, lvl, target);
				} else {
					whois(event.getHook(), me, lvl, target);
				}
			} catch (ServerApi.ApiException e) {
				answer(event.getHook(), error(e.getMessage()));
			}
		});
	}

	void autocomplete(CommandAutoCompleteInteractionEvent event) {
		OptionMapping type = event.getOption("type");
		if (type == null || !"item".equals(type.getAsString())) {
			event.replyChoices(List.of()).queue(null, e -> { });
			return;
		}
		String typed = event.getFocusedOption().getValue().toLowerCase(Locale.ROOT);
		List<Command.Choice> choices = new ArrayList<>();
		for (Map.Entry<String, String> item : server.items().entrySet()) {
			if (item.getKey().toLowerCase(Locale.ROOT).contains(typed) || item.getValue().toLowerCase(Locale.ROOT).contains(typed)) {
				choices.add(new Command.Choice(clip(item.getValue() + " (" + item.getKey() + ")", 100), item.getKey()));
				if (choices.size() == 25) {
					break;
				}
			}
		}
		event.replyChoices(choices).queue(null, e -> { });
	}

	// ---- Views ----

	private void whois(InteractionHook hook, Member me, int lvl, Target target) throws ServerApi.ApiException {
		JsonObject p = server.staffProfile(target.discordId(), target.ign());
		EmbedBuilder e = base(p, lvl >= 1 ? color(p) : BLUE).setDescription(status(p));
		e.addField("🎮 Minecraft", "**" + str(p, "username") + "**", true);
		e.addField("🔗 Discord", discordLine(p), true);
		if (p.has("level") && !p.get("level").isJsonNull()) {
			e.addField("🛡️ Staff", cap(str(p, "level")), true);
		}
		answer(hook, e);
		log(new EmbedBuilder().setColor(BLUE).setTitle("🔎 Lookup · whois").setDescription(staff(me, lvl) + " looked up " + who(p)));
	}

	private void profile(InteractionHook hook, Member me, int lvl, Target target) throws ServerApi.ApiException {
		JsonObject p = server.staffProfile(target.discordId(), target.ign());
		answer(hook, profileEmbed(p, "Velo profile"));
		log(new EmbedBuilder().setColor(BLUE).setTitle("🔎 Lookup · profile").setDescription(staff(me, lvl) + " viewed the profile of " + who(p)));
	}

	private EmbedBuilder profileEmbed(JsonObject p, String title) {
		EmbedBuilder e = base(p, color(p)).setDescription(status(p));
		e.setAuthor(title, null, head(str(p, "uuid")));
		e.addField("🔗 Discord", discordLine(p), true);
		e.addField("🛡️ Staff", p.has("level") && !p.get("level").isJsonNull() ? cap(str(p, "level")) : "—", true);
		e.addField("⭐ Velo+", plusLine(p), true);
		e.addField("🪙 Coins", String.format(Locale.ROOT, "**%,d**", p.get("balance").getAsInt()), true);
		JsonArray owned = p.getAsJsonArray("owned");
		e.addField("🎨 Cosmetics", "**" + owned.size() + "** owned\n" + byType(owned), true);
		e.addField("🏅 Badges", badges(p), true);
		e.addField("⛔ Ban", banLine(p), false);
		long reports = p.has("reportsAgainst") ? p.get("reportsAgainst").getAsLong() : 0;
		e.addField("🚩 Player reports against them", reports == 0 ? "None" : "**" + reports + "** (see the staff panel)", true);
		e.addField("🧥 Custom cloak", bool(p, "customCape") ? "Uploaded" : "—", true);
		JsonArray ledger = p.getAsJsonArray("ledger");
		if (ledger != null && !ledger.isEmpty()) {
			StringBuilder sb = new StringBuilder();
			for (JsonElement el : ledger) {
				JsonObject l = el.getAsJsonObject();
				int delta = l.get("delta").getAsInt();
				sb.append(String.format(Locale.ROOT, "`%+,7d` %s <t:%d:R>%n", delta, clip(reason(l), 40), l.get("createdAt").getAsLong() / 1000));
				if (sb.length() > 900) {
					break;
				}
			}
			e.addField("📒 Last coin changes", sb.toString(), false);
		}
		return e;
	}

	private void cosmetics(InteractionHook hook, Member me, int lvl, Target target) throws ServerApi.ApiException {
		JsonObject p = server.staffProfile(target.discordId(), target.ign());
		Map<String, List<String>> groups = new TreeMap<>();
		for (JsonElement el : p.getAsJsonArray("owned")) {
			String id = el.getAsString();
			groups.computeIfAbsent(type(id), k -> new ArrayList<>()).add(server.itemName(id));
		}
		EmbedBuilder e = base(p, PURPLE).setAuthor("Cosmetics", null, head(str(p, "uuid")))
				.setDescription("**" + p.getAsJsonArray("owned").size() + "** cosmetics owned");
		int fields = 0;
		for (Map.Entry<String, List<String>> g : groups.entrySet()) {
			if (fields++ == 24) {
				break;
			}
			List<String> names = g.getValue();
			names.sort(String.CASE_INSENSITIVE_ORDER);
			e.addField(typeEmoji(g.getKey()) + " " + cap(g.getKey()) + " (" + names.size() + ")", clip(String.join(", ", names), 1024), false);
		}
		answer(hook, e);
		log(new EmbedBuilder().setColor(BLUE).setTitle("🔎 Lookup · cosmetics").setDescription(staff(me, lvl) + " viewed the cosmetics of " + who(p)));
	}

	private void bugReport(InteractionHook hook, Member me, int lvl, Target target, boolean crashes) throws ServerApi.ApiException {
		JsonObject a = server.staffBugReport(target.discordId(), target.ign(), crashes);
		JsonObject r = a.getAsJsonObject("report");
		String uuid = str(a, "uuid");
		String kind = "crash".equals(str(r, "kind")) ? "💥 Crash report" : "🐞 Bug report";
		EmbedBuilder e = new EmbedBuilder().setColor("crash".equals(str(r, "kind")) ? RED : GOLD)
				.setAuthor(kind + " · " + str(a, "username"), null, head(uuid))
				.setTitle(clip(str(r, "title") == null || str(r, "title").isBlank() ? "(no title)" : str(r, "title"), 250))
				.setDescription(clip(str(r, "message") == null || str(r, "message").isBlank() ? "*No description*" : str(r, "message"), 1800))
				.setThumbnail(head(uuid));
		e.addField("🕒 Sent", "<t:" + r.get("createdAt").getAsLong() / 1000 + ":f>", true);
		e.addField("📍 From", cap(or(str(r, "source"), "?")) + (str(r, "area") != null ? " · " + str(r, "area") : ""), true);
		e.addField("📌 Status", cap(or(str(r, "status"), "new")) + (bool(r, "auto") ? " · automatic" : ""), true);
		if (r.has("system") && r.get("system").isJsonObject()) {
			StringBuilder sb = new StringBuilder();
			for (Map.Entry<String, JsonElement> s : r.getAsJsonObject("system").entrySet()) {
				sb.append(s.getKey()).append(": ").append(s.getValue().isJsonNull() ? "" : s.getValue().getAsString()).append('\n');
			}
			e.addField("🖥️ System", "```yaml\n" + clip(sb.toString(), 990) + "```", false);
		}
		List<String> mods = strings(r, "mods");
		if (!mods.isEmpty()) {
			e.addField("🧩 Mods (" + mods.size() + ")", clip(String.join(", ", mods), 1024), false);
		}
		List<String> modules = strings(r, "modules");
		if (!modules.isEmpty()) {
			e.addField("⚙️ Velo modules on (" + modules.size() + ")", clip(String.join(", ", modules), 1024), false);
		}
		String crash = str(r, "crash");
		if (crash != null && !crash.isBlank()) {
			e.addField("💥 Crash", "```\n" + clip(crash.strip(), 900) + "```", false);
		}
		if (str(r, "note") != null && !str(r, "note").isBlank()) {
			e.addField("📝 Team note", clip(str(r, "note"), 1024), false);
		}
		int total = a.get("total").getAsInt();
		e.setFooter("Report " + str(r, "id") + " · " + total + (total == 1 ? " report" : " reports") + " from this player · full log attached · "
				+ "disappears in " + seconds() / 60 + " min");
		// Everything in one text file: the log is far too long for an embed.
		StringBuilder file = new StringBuilder();
		file.append(kind).append(" from ").append(str(a, "username")).append(" (").append(uuid).append(")\n");
		file.append("Sent: ").append(Instant.ofEpochMilli(r.get("createdAt").getAsLong())).append("\nTitle: ").append(or(str(r, "title"), "")).append("\n\n");
		file.append(or(str(r, "message"), "")).append("\n\n");
		if (r.has("system") && r.get("system").isJsonObject()) {
			file.append("== System ==\n");
			r.getAsJsonObject("system").entrySet().forEach(s -> file.append(s.getKey()).append(": ").append(s.getValue()).append('\n'));
		}
		file.append("\n== Mods ==\n").append(String.join("\n", mods)).append("\n\n== Modules ==\n").append(String.join("\n", modules));
		if (r.has("doctor") && !r.get("doctor").isJsonNull()) {
			file.append("\n\n== Launcher Doctor ==\n").append(r.get("doctor"));
		}
		if (crash != null) {
			file.append("\n\n== Crash ==\n").append(crash);
		}
		file.append("\n\n== Log ==\n").append(or(str(r, "log"), "(no log)"));
		hook.editOriginalEmbeds(e.build()).setFiles(FileUpload.fromData(file.toString().getBytes(StandardCharsets.UTF_8),
				"report-" + str(a, "username") + ".txt")).queue(m -> expire(hook), err -> { });
		log(new EmbedBuilder().setColor(BLUE).setTitle("🔎 Lookup · bug report").setDescription(staff(me, lvl) + " opened the newest "
				+ (crashes ? "bug/crash" : "bug") + " report of " + who(a) + " (`" + str(r, "id") + "`)"));
	}

	// ---- Actions (with a Confirm button) ----

	private void askBan(InteractionHook hook, Member me, Target target, String services, int days, String reason) throws ServerApi.ApiException {
		JsonObject p = server.staffProfile(target.discordId(), target.ign());
		JsonObject req = new JsonObject();
		JsonArray list = new JsonArray();
		for (String s : "all".equals(services) ? List.of("network", "friends", "capes", "parties", "voice") : List.of(services)) {
			list.add(s);
		}
		req.add("services", list);
		req.addProperty("days", days);
		req.addProperty("reason", reason);
		String summary = "Ban from **" + serviceNames(list) + "** " + (days == 0 ? "**permanently**" : "for **" + days + (days == 1 ? " day**" : " days**"))
				+ "\nReason: " + reason;
		confirm(hook, me, "ban", p, req, summary, RED);
	}

	private void askUnban(InteractionHook hook, Member me, Target target, String reason) throws ServerApi.ApiException {
		JsonObject p = server.staffProfile(target.discordId(), target.ign());
		if (!p.has("ban") || p.get("ban").isJsonNull()) {
			answer(hook, error(str(p, "username") + " isn't banned."));
			return;
		}
		JsonObject req = new JsonObject();
		req.addProperty("reason", reason);
		confirm(hook, me, "unban", p, req, "Lift the ban (" + banLine(p) + ")\nReason: " + reason, GREEN);
	}

	private void askRefund(InteractionHook hook, Member me, Target target, String type, String amount, boolean take, String reason)
			throws ServerApi.ApiException {
		JsonObject req = new JsonObject();
		req.addProperty("type", type);
		req.addProperty("revoke", take);
		req.addProperty("note", reason);
		String what;
		switch (type) {
			case "coins", "plus" -> {
				if (take && type.equals("plus")) {
					what = "**end their Velo+**";
				} else {
					int n;
					try {
						n = Integer.parseInt(amount == null ? "" : amount.strip());
					} catch (NumberFormatException ex) {
						answer(hook, error("`amount` must be a number of " + (type.equals("coins") ? "coins" : "days") + "."));
						return;
					}
					if (n <= 0) {
						answer(hook, error("`amount` must be more than 0."));
						return;
					}
					req.addProperty("value", String.valueOf(n));
					what = type.equals("coins") ? String.format(Locale.ROOT, "**%,d Velo Coins**", n) : "**" + n + " days of Velo+**";
				}
			}
			case "item" -> {
				String id = server.resolveItem(amount);
				if (id == null) {
					answer(hook, error("Pick the cosmetic from the list in `amount` (type to search)."));
					return;
				}
				req.addProperty("value", id);
				what = "the cosmetic **" + server.itemName(id) + "** (`" + id + "`)";
			}
			default -> what = "the **OG badge**";
		}
		JsonObject p = server.staffProfile(target.discordId(), target.ign());
		String summary = (take ? "**Take away** " : "**Give** ") + what + "\nReason: " + reason;
		confirm(hook, me, "refund", p, req, summary, take ? RED : GOLD);
	}

	private void confirm(InteractionHook hook, Member me, String kind, JsonObject p, JsonObject req, String summary, int color) {
		cleanup();
		String id = Long.toString(RANDOM.nextLong() & Long.MAX_VALUE, 36);
		Target target = new Target(null, str(p, "uuid"));
		pending.put(id, new Pending(me.getId(), System.currentTimeMillis(), kind, target, req, summary));
		EmbedBuilder e = base(p, color).setAuthor("Confirm · " + cap(kind), null, head(str(p, "uuid")))
				.setDescription(summary + "\n\n" + status(p))
				.addField("🔗 Discord", discordLine(p), true).addField("🪙 Coins", String.format(Locale.ROOT, "%,d", p.get("balance").getAsInt()), true)
				.addField("⛔ Ban", banLine(p), true);
		hook.editOriginalEmbeds(e.setFooter("Press Confirm within 5 minutes · logged in the staff log").build())
				.setComponents(ActionRow.of(Button.danger(BUTTON + "ok:" + id, "Confirm " + kind), Button.secondary(BUTTON + "no:" + id, "Cancel")))
				.queue(m -> expire(hook), err -> { });
	}

	void button(ButtonInteractionEvent event) {
		String[] parts = event.getComponentId().split(":");
		if (parts.length != 3) {
			return;
		}
		Pending p = pending.remove(parts[2]);
		if (p == null || System.currentTimeMillis() - p.at() > 300_000) {
			event.editMessage("This expired - run the command again.").setEmbeds().setComponents().queue();
			return;
		}
		Member me = event.getMember();
		int lvl = level(me);
		if (!p.staffId().equals(event.getUser().getId()) || lvl < needed(p.kind())) {
			event.reply("Not yours.").setEphemeral(true).queue();
			return;
		}
		if (parts[1].equals("no")) {
			event.editMessage("Cancelled - nothing changed.").setEmbeds().setComponents().queue(h -> h.deleteOriginal().queueAfter(10, TimeUnit.SECONDS));
			return;
		}
		event.deferEdit().queue();
		InteractionHook hook = event.getHook();
		Thread.ofVirtual().start(() -> {
			JsonObject req = p.request();
			req.addProperty("target", p.target().ign());
			JsonObject by = new JsonObject();
			by.addProperty("discordId", me.getId());
			by.addProperty("name", me.getUser().getName());
			by.addProperty("level", levelName(lvl).toLowerCase(Locale.ROOT));
			req.add("by", by);
			try {
				JsonObject after = switch (p.kind()) {
					case "ban" -> server.staffAction("ban", req);
					case "unban" -> server.staffAction("unban", req);
					default -> server.staffAction("refund", req);
				};
				String icon = switch (p.kind()) {
					case "ban" -> "⛔";
					case "unban" -> "✅";
					default -> "💸";
				};
				int color = switch (p.kind()) {
					case "ban" -> RED;
					case "unban" -> GREEN;
					default -> GOLD;
				};
				hook.editOriginalEmbeds(profileEmbed(after, icon + " Done · " + cap(p.kind())).setColor(color).build()).setComponents()
						.queue(null, err -> { });
				log(new EmbedBuilder().setColor(color).setTitle(icon + " " + cap(p.kind())).setThumbnail(head(str(after, "uuid")))
						.addField("Staff", staff(me, lvl), true).addField("Player", who(after), true)
						.addField("What", clip(p.summary(), 1024), false)
						.addField("Now", "⭐ " + plusLine(after) + " · 🪙 " + String.format(Locale.ROOT, "%,d", after.get("balance").getAsInt())
								+ " · ⛔ " + banLine(after), false));
			} catch (ServerApi.ApiException e) {
				hook.editOriginalEmbeds(error(e.getMessage()).build()).setComponents().queue(null, err -> { });
				log(new EmbedBuilder().setColor(GREY).setTitle("⚠️ Failed · " + cap(p.kind())).addField("Staff", staff(me, lvl), true)
						.addField("Player", "`" + p.target().ign() + "`", true).addField("What", clip(p.summary(), 1024), false)
						.addField("Server said", clip(e.getMessage(), 1024), false));
			}
		});
	}

	private void cleanup() {
		long now = System.currentTimeMillis();
		pending.values().removeIf(p -> now - p.at() > 300_000);
	}

	// ---- Replies and the log ----

	private int seconds() {
		return Math.max(15, Math.min(840, config.staffReplySeconds));   // the interaction token lives 15 minutes
	}

	private void answer(InteractionHook hook, EmbedBuilder embed) {
		embed.setFooter((embed.build().getFooter() != null ? embed.build().getFooter().getText() + " · " : "") + "disappears in " + seconds() / 60 + " min");
		hook.editOriginalEmbeds(embed.build()).setComponents().queue(m -> expire(hook), err -> { });
	}

	private void expire(InteractionHook hook) {
		hook.deleteOriginal().queueAfter(seconds(), TimeUnit.SECONDS, null, err -> { });
	}

	private void log(EmbedBuilder embed) {
		String id = config.staffLogChannelId;
		TextChannel channel = id == null || id.isBlank() || jda == null ? null : jda.getTextChannelById(id);
		if (channel == null) {
			System.out.println("[staff] " + embed.build().getTitle() + " - " + embed.build().getDescription());
			return;
		}
		channel.sendMessageEmbeds(embed.setTimestamp(Instant.now()).build()).setAllowedMentions(List.of()).queue(null,
				e -> System.err.println("Couldn't write the staff log: " + e.getMessage()));
	}

	private net.dv8tion.jda.api.JDA jda;

	void attach(net.dv8tion.jda.api.JDA jda) {
		this.jda = jda;
	}

	// ---- Pieces ----

	private static Target target(OptionMapping user, OptionMapping ign) {
		if (user != null) {
			User u = user.getAsUser();
			return new Target(u.getId(), null);
		}
		if (ign != null && !ign.getAsString().isBlank()) {
			return new Target(null, ign.getAsString().strip());
		}
		return null;
	}

	private static EmbedBuilder base(JsonObject p, int color) {
		String uuid = str(p, "uuid");
		return new EmbedBuilder().setColor(color).setTitle(str(p, "username"), "https://namemc.com/profile/" + uuid)
				.setThumbnail("https://mc-heads.net/body/" + uuid + "/120").setFooter(dashed(uuid));
	}

	private static EmbedBuilder error(String message) {
		return new EmbedBuilder().setColor(GREY).setDescription("⚠️ " + message);
	}

	private static String head(String uuid) {
		return "https://mc-heads.net/avatar/" + uuid + "/64";
	}

	private static int color(JsonObject p) {
		if (p.has("ban") && !p.get("ban").isJsonNull()) {
			return RED;
		}
		if (p.has("level") && !p.get("level").isJsonNull()) {
			return BLUE;
		}
		return bool(p, "plus") ? GOLD : 0x2B2D31;
	}

	private static String status(JsonObject p) {
		if (!bool(p, "online")) {
			return "⚫ Offline";
		}
		JsonObject a = p.has("activity") && p.get("activity").isJsonObject() ? p.getAsJsonObject("activity") : null;
		String detail = a == null ? null : str(a, "detail");
		String kind = a == null ? null : str(a, "kind");
		return "🟢 Online" + (kind != null ? " · " + kind : "") + (detail != null && !detail.isBlank() ? " · " + detail : "");
	}

	private static String discordLine(JsonObject p) {
		if (!p.has("discord") || p.get("discord").isJsonNull()) {
			return "Not linked";
		}
		JsonObject d = p.getAsJsonObject("discord");
		return "<@" + str(d, "id") + ">\nlinked <t:" + d.get("linkedAt").getAsLong() / 1000 + ":R>";
	}

	private static String plusLine(JsonObject p) {
		if (!bool(p, "plus")) {
			return "—";
		}
		long until = p.get("plusUntil").getAsLong();
		if (until >= FOREVER_FROM) {
			return "Forever";
		}
		return until > 0 ? "until <t:" + until / 1000 + ":D>" : "Active (role)";
	}

	private static String badges(JsonObject p) {
		List<String> out = new ArrayList<>();
		if (bool(p, "plus")) {
			out.add("⭐ Velo+");
		}
		if (p.has("level") && !p.get("level").isJsonNull()) {
			out.add("🛡️ Staff");
		}
		if (p.has("og") && p.get("og").isJsonObject()) {
			JsonObject og = p.getAsJsonObject("og");
			if (bool(og, "eligible")) {
				out.add("🏅 OG" + (bool(og, "granted") && !bool(og, "earned") ? " (given by staff)" : ""));
			}
		}
		return out.isEmpty() ? "—" : String.join("\n", out);
	}

	private static String banLine(JsonObject p) {
		if (!p.has("ban") || p.get("ban").isJsonNull()) {
			return "Not banned";
		}
		JsonObject b = p.getAsJsonObject("ban");
		long until = b.has("until") ? b.get("until").getAsLong() : 0;
		return "**" + serviceNames(b.getAsJsonArray("services")) + "** · " + (until == 0 ? "permanent" : "until <t:" + until / 1000 + ":f>")
				+ "\n" + clip(or(str(b, "reason"), "no reason"), 200) + " — " + or(str(b, "by"), "?");
	}

	private static String serviceNames(JsonArray services) {
		List<String> names = new ArrayList<>();
		for (JsonElement s : services) {
			names.add(switch (s.getAsString()) {
				case "network" -> "Velo network";
				case "friends" -> "Friends & messages";
				case "capes" -> "Custom cloaks";
				case "parties" -> "Parties";
				case "voice" -> "Voice";
				default -> s.getAsString();
			});
		}
		return names.size() == 5 ? "Everything" : String.join(", ", names);
	}

	private String byType(JsonArray owned) {
		Map<String, Integer> counts = new TreeMap<>();
		for (JsonElement el : owned) {
			counts.merge(type(el.getAsString()), 1, Integer::sum);
		}
		StringBuilder sb = new StringBuilder();
		counts.forEach((t, n) -> sb.append(typeEmoji(t)).append(' ').append(n).append(' ').append(t).append('\n'));
		return clip(sb.toString(), 900);
	}

	/** The cosmetic's kind from its id ("wings_frost" - wings); store items without a prefix count as "other". */
	private static String type(String id) {
		int u = id.indexOf('_');
		String t = u > 0 ? id.substring(0, u) : "other";
		return switch (t) {
			case "wings", "cape", "aura", "emote", "killfx", "wear", "pet", "shield", "bundle" -> t;
			default -> "other";
		};
	}

	private static String typeEmoji(String type) {
		return switch (type) {
			case "wings" -> "🪽";
			case "cape" -> "🧥";
			case "aura" -> "✨";
			case "emote" -> "💃";
			case "killfx" -> "💥";
			case "wear" -> "🎩";
			case "pet" -> "🐾";
			case "shield" -> "🛡️";
			default -> "📦";
		};
	}

	private static String reason(JsonObject l) {
		String r = or(str(l, "reason"), "");
		String ref = str(l, "ref");
		return ref != null && !ref.isBlank() && !ref.equals(r) ? r + " · " + ref : r;
	}

	private static String staff(Member me, int lvl) {
		return me == null ? "?" : me.getAsMention() + " (" + levelName(lvl) + ")";
	}

	private static String who(JsonObject p) {
		String name = "**" + str(p, "username") + "**";
		if (p.has("discord") && p.get("discord").isJsonObject()) {
			return name + " (<@" + str(p.getAsJsonObject("discord"), "id") + ">)";
		}
		return name;
	}

	private static String dashed(String uuid) {
		if (uuid == null || uuid.length() != 32) {
			return uuid == null ? "" : uuid;
		}
		return uuid.substring(0, 8) + "-" + uuid.substring(8, 12) + "-" + uuid.substring(12, 16) + "-" + uuid.substring(16, 20) + "-" + uuid.substring(20);
	}

	private static List<String> strings(JsonObject o, String key) {
		List<String> out = new ArrayList<>();
		if (o.has(key) && o.get(key).isJsonArray()) {
			o.getAsJsonArray(key).forEach(e -> out.add(e.isJsonNull() ? "" : e.getAsString()));
		}
		return out;
	}

	private static String str(JsonObject o, String key) {
		return o != null && o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : null;
	}

	private static boolean bool(JsonObject o, String key) {
		return o != null && o.has(key) && !o.get(key).isJsonNull() && o.get(key).getAsBoolean();
	}

	private static boolean bool(OptionMapping o) {
		return o != null && o.getAsBoolean();
	}

	private static String or(String s, String fallback) {
		return s == null ? fallback : s;
	}

	private static String cap(String s) {
		return s == null || s.isEmpty() ? "" : Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}

	static String clip(String s, int max) {
		if (s == null) {
			return "";
		}
		return s.length() <= max ? s : s.substring(0, Math.max(0, max - 1)) + "…";
	}
}
