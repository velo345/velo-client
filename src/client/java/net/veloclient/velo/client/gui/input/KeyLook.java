package net.veloclient.velo.client.gui.input;

/**
 * How one key or mouse button should look: {@code tint} is the colour of what's bound to it (0 = nothing), {@code tag}
 * the action's name (shown only where it fits whole).
 */
public record KeyLook(int tint, boolean conflict, boolean selected, boolean free, boolean reserved, boolean dim, String tag) {
}
