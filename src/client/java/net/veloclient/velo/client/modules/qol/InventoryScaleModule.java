package net.veloclient.velo.client.modules.qol;

import net.veloclient.velo.module.AbstractModule;
import net.veloclient.velo.module.ConfigField;
import net.veloclient.velo.module.Configurable;
import net.veloclient.velo.module.ModuleCategory;
import net.veloclient.velo.module.SafetyTag;

import java.util.List;

/** Inventory Size: draws inventories and containers bigger or smaller than the rest of the interface. See InventoryScale. */
public final class InventoryScaleModule extends AbstractModule implements Configurable {

	private static InventoryScaleModule instance;

	private double percent = 100;

	public InventoryScaleModule() {
		super("inventory-scale", "Inventory Size", "Makes your inventory, chests and other containers bigger or smaller.",
				ModuleCategory.QOL, SafetyTag.ALWAYS_SAFE, true);
		instance = this;
	}

	/** The size the player asked for, 1 = like the rest of the interface. */
	static double wanted() {
		return instance != null && instance.isEnabled() ? instance.percent / 100.0 : 1.0;
	}

	@Override
	public List<ConfigField> configFields() {
		return List.of(new ConfigField.SliderField("Inventory Size", 50, 200, () -> percent, v -> percent = Math.round(v),
				v -> InventoryScale.blocker() != null ? "off with " + InventoryScale.blocker()
						: Math.round(InventoryScale.snapped(v / 100.0) * 100) + "%"));
	}
}
