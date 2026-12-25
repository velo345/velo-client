package net.veloclient.velo.client.modules.utility;

import net.veloclient.velo.client.namestyle.NameStyles;
import net.veloclient.velo.client.network.VeloServerClient;
import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

import java.util.List;

import net.veloclient.velo.client.network.WornBadges;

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
		// Up to two of the badges this account may wear; the number is their order in front of your name.
		int at = 1;
		fields.add(at++, new ConfigField.HeaderField("Badges (pick up to " + WornBadges.MAX + ")"));
		for (String id : WornBadges.ALL) {
			if (WornBadges.mayWear(id)) {
				fields.add(at++, new ConfigField.PickField(WornBadges.title(id), id,
						() -> WornBadges.place(id), () -> WornBadges.toggle(id)));
			}
		}
		fields.add(at, new ConfigField.HeaderField("Name styles"));
		return fields;
	}

	private List<ConfigField> baseFields() {
		return List.of(new ConfigField.ToggleField("Share Custom Cloak",
				() -> VeloServerClient.shareCustomCapes, v -> VeloServerClient.shareCustomCapes = v),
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
