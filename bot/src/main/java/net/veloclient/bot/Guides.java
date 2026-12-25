package net.veloclient.bot;

import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;

import java.util.EnumSet;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@code /guide}: anyone can post a short how-to video. The answer is public and carries a plain link to the file, which
 * Discord shows as a player. It can point at one member - never at {@code @everyone}, a role, or (unless you are on the
 * team yourself) a team member - and it can't be spammed.
 */
final class Guides {

	private record Guide(String choice, String line, String url) {
	}

	private static final String BASE = "https://velo-client.com/dl/guides/";
	private static final Map<String, Guide> GUIDES = Map.of(
			"game", new Guide("Report a bug in the game", "How to report a bug **in the game**", BASE + "report-a-bug-in-game.mp4"),
			"launcher", new Guide("Report a bug in the launcher", "How to report a bug **in the launcher**", BASE + "report-a-bug-launcher.mp4"));

	private static final long PER_MEMBER_MILLIS = 60_000;
	private static final long PER_CHANNEL_MILLIS = 20_000;

	private final Map<String, Long> memberAt = new ConcurrentHashMap<>();
	private final Map<String, Long> channelAt = new ConcurrentHashMap<>();

	static SlashCommandData command() {
		OptionData type = new OptionData(OptionType.STRING, "type", "Which guide", true);
		type.addChoice(GUIDES.get("game").choice(), "game");
		type.addChoice(GUIDES.get("launcher").choice(), "launcher");
		return Commands.slash("guide", "Post a short how-to video").addOptions(type,
				new OptionData(OptionType.USER, "member", "Who it is for", false));
	}

	void handle(SlashCommandInteractionEvent event) {
		OptionMapping type = event.getOption("type");
		Guide guide = type == null ? null : GUIDES.get(type.getAsString());
		Member asker = event.getMember();
		if (guide == null || asker == null) {
			event.reply("That guide doesn't exist.").setEphemeral(true).queue();
			return;
		}
		OptionMapping option = event.getOption("member");
		Member target = option == null ? null : option.getAsMember();
		if (option != null && (target == null || target.getUser().isBot())) {
			event.reply("Pick a member of this server (not a bot).").setEphemeral(true).queue();
			return;
		}
		boolean team = team(asker);
		if (target != null && !team && team(target)) {
			event.reply("You can't ping team members with a guide. Post it without a member, or pick another one.").setEphemeral(true).queue();
			return;
		}
		long now = System.currentTimeMillis();
		long wait = Math.max(left(memberAt.get(asker.getId()), PER_MEMBER_MILLIS, now),
				team ? 0 : left(channelAt.get(event.getChannel().getId()), PER_CHANNEL_MILLIS, now));
		if (wait > 0) {
			event.reply("Slow down a little - try again in " + (wait / 1000 + 1) + " s.").setEphemeral(true).queue();
			return;
		}
		memberAt.put(asker.getId(), now);
		channelAt.put(event.getChannel().getId(), now);
		var reply = event.reply((target == null ? "" : target.getAsMention() + " ") + guide.line() + ": " + guide.url())
				// only the chosen member is ever pinged, whatever the text holds
				.setAllowedMentions(EnumSet.noneOf(Message.MentionType.class));
		if (target != null) {
			reply.mentionUsers(target.getId());
		}
		reply.queue();
	}

	private static long left(Long since, long gap, long now) {
		return since == null ? 0 : Math.max(0, since + gap - now);
	}

	private static boolean team(Member member) {
		return member.hasPermission(Permission.MODERATE_MEMBERS) || member.hasPermission(Permission.MESSAGE_MANAGE)
				|| member.hasPermission(Permission.MANAGE_SERVER);
	}
}
