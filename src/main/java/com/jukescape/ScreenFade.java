package com.jukescape;

import net.runelite.api.Client;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;

/**
 * The game's fade-to-black overlay, which boss modes watch to change songs as the screen fades in on a new place.
 * <p>
 * Confirmed in game (Doom delves and Yama's Judges): the overlay's black layer is fully black at opacity 0 and clears
 * as its opacity rises; once clear, the overlay closes, though it sometimes lingers, invisible, for a few ticks. When
 * the player is moved, it closes and reopens on the same tick.
 */
final class ScreenFade
{
	private ScreenFade()
	{
	}

	/**
	 * Whether the fade overlay is open at all.
	 */
	static boolean showing(Client client)
	{
		return client.getWidget(InterfaceID.FadeOverlay.UNIVERSE) != null;
	}

	/**
	 * Whether the screen is fully black.
	 */
	static boolean black(Client client)
	{
		Widget fader = client.getWidget(InterfaceID.FadeOverlay.FADER);
		return fader != null && fader.getOpacity() == 0;
	}

	/**
	 * Whether the black layer is partly see-through: fading in, or fading out.
	 */
	static boolean clearing(Client client)
	{
		Widget fader = client.getWidget(InterfaceID.FadeOverlay.FADER);
		return fader != null && fader.getOpacity() > 0;
	}
}
