package net.veloclient.velo.client.modules.utility;

import net.veloclient.velo.client.namestyle.NameStyles;
import net.veloclient.velo.client.network.VeloServerClient;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

import java.util.List;

/**
 * Connects to whichever Velo Client server is configured in {@code
 * network.json} (see {@code VeloNetworkConfig}, server/README.md) - Velo
 * Client's own official server by default - so this client can see the
 * "which client is this player using" badge and equipped cape on *other*
 * online Velo Client users, not just itself - Store capes by catalog id, and
 * (with "Share Custom Cloak" on) your own imported cape, uploaded once to that
 * server. On by default; still a genuine no-op if {@code network.json} is
 * hand-edited to blank out {@code serverUrl}.
 */
public final class VeloNetworkModule extends AbstractModule implements Configurable {

	public VeloNetworkModule() {
		super("velo-network", "Velo Network",
				"See other online Velo Client users' badge and cloak, and share yours (including your own custom cloak) with them.",
				ModuleCategory.COSMETICS, SafetyTag.COSMETIC_ONLY, true);
	}

	@Override
	public void onEnable() {
		VeloServerClient.start();
	}

	@Override
	public void onDisable() {
		VeloServerClient.stop();
	}

	@Override
	public List<ConfigField> configFields() {
		List<ConfigField> fields = new java.util.ArrayList<>(baseFields());
		boolean og = net.veloclient.velo.client.network.OgBadgeSetting.eligible();
		boolean creator = net.veloclient.velo.client.network.CreatorBadgeSetting.eligible();
		String staff = net.veloclient.velo.client.network.StaffBadgeSetting.level();
		if (staff != null) {
			fields.add(1, new ConfigField.ChoiceField("Team badge", List.of("Shown", "Hidden"),
					() -> net.veloclient.velo.client.network.StaffBadgeSetting.show() ? "Shown" : "Hidden",
					v -> net.veloclient.velo.client.network.StaffBadgeSetting.setShow("Shown".equals(v))));
		}
		List<String> partners = net.veloclient.velo.client.network.PartnerBadgeSetting.eligible();
		if (!partners.isEmpty()) {
			List<String> choices = new java.util.ArrayList<>(List.of("none"));
			choices.addAll(partners);
			fields.add(1, new ConfigField.ChoiceField("Partner badge", choices,
					() -> java.util.Objects.requireNonNullElse(net.veloclient.velo.client.network.PartnerBadgeSetting.use(), "none"),
					v -> net.veloclient.velo.client.network.PartnerBadgeSetting.setUse("none".equals(v) ? null : v)));
		}
		if (og || creator) {
			// Server-decided: opt-in OG or creator badge instead of the normal one.
			List<String> badges = new java.util.ArrayList<>(List.of("Normal"));
			if (og) {
				badges.add("OG");
			}
			if (creator) {
				badges.add("Creator");
			}
			fields.add(1, new ConfigField.ChoiceField("Badge", badges,
					() -> net.veloclient.velo.client.network.CreatorBadgeSetting.showing() ? "Creator"
							: net.veloclient.velo.client.network.OgBadgeSetting.showing() ? "OG" : "Normal",
					v -> {
						net.veloclient.velo.client.network.OgBadgeSetting.setUse("OG".equals(v));
						net.veloclient.velo.client.network.CreatorBadgeSetting.setUse("Creator".equals(v));
						if (!"Normal".equals(v)) {
							net.veloclient.velo.client.network.PartnerBadgeSetting.setUse(null);
						}
					}));
		}
		return fields;
	}

	/** The badge choice lives in og-badge.json (shared with the launcher) - a profile copy would undo a launcher switch. */
	@Override
	public boolean persistField(String label) {
		return !"Badge".equals(label);
	}

		private List<ConfigField> baseFields() {
		return List.of(new ConfigField.ToggleField("Share Custom Cloak",
				() -> VeloServerClient.shareCustomCapes, v -> VeloServerClient.shareCustomCapes = v),
				new ConfigField.ToggleField("Show the + of Velo+ on my badge",
						net.veloclient.velo.client.network.PlusBadgeSetting::show, net.veloclient.velo.client.network.PlusBadgeSetting::set),
				// What you see of other Velo+ players' name styles (your own is set up in the Locker).
				new ConfigField.ToggleField("Others' Name Styles", () -> NameStyles.viewer().others(), v -> {
					var c = NameStyles.viewer();
					NameStyles.setViewer(new NameStyles.Viewer(v, c.chat(), c.tab(), c.nameTags(), c.animate()));
				}),
				new ConfigField.ToggleField("Name Styles in Chat", () -> NameStyles.viewer().chat(), v -> {
					var c = NameStyles.viewer();
					NameStyles.setViewer(new NameStyles.Viewer(c.others(), v, c.tab(), c.nameTags(), c.animate()));
				}),
				new ConfigField.ToggleField("Name Styles in Tab List", () -> NameStyles.viewer().tab(), v -> {
					var c = NameStyles.viewer();
					NameStyles.setViewer(new NameStyles.Viewer(c.others(), c.chat(), v, c.nameTags(), c.animate()));
				}),
				new ConfigField.ToggleField("Name Styles Above Heads", () -> NameStyles.viewer().nameTags(), v -> {
					var c = NameStyles.viewer();
					NameStyles.setViewer(new NameStyles.Viewer(c.others(), c.chat(), c.tab(), v, c.animate()));
				}),
				new ConfigField.ToggleField("Animate Others' Names", () -> NameStyles.viewer().animate(), v -> {
					var c = NameStyles.viewer();
					NameStyles.setViewer(new NameStyles.Viewer(c.others(), c.chat(), c.tab(), c.nameTags(), v));
				}));
	}
}
