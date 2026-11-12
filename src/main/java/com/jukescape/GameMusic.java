package com.jukescape;

import net.runelite.api.Client;
import net.runelite.api.MidiRequest;

/**
 * Keeps the game's own music out of the way while a replacement plays, and puts it back after. Client thread only.
 * <p>
 * Confirmed in game, and from the client: {@link Client#setMusicVolume} only applies a volume to the songs playing at
 * that moment and doesn't change the player's setting, which {@link Client#getMusicVolume} reads (75 right after
 * turning the music down to 1). The game also puts its songs back to the setting whenever its interface changes, like
 * switching side tabs. So the music is turned down every frame while a replacement plays, and put back to the
 * setting both when the replacement stops and as the game's next song starts, a little later.
 */
final class GameMusic
{
	/**
	 * What the game's own music is turned down to while a replacement plays. At 0 the game drops its track and only
	 * the settings slider script (which plugins aren't allowed to run, it sends a packet) brings it back. At 1 the
	 * track keeps playing inaudibly, so restoring is just setting the volume back.
	 */
	static final int TURNED_DOWN = 1;
	/**
	 * How long after a replacement stops to watch for the game's next song starting, about 6 s. In game it started
	 * within 2 s.
	 */
	static final int RESTORE_TICKS = 10;

	private final Client client;
	/**
	 * The player's music setting from before turning the music down, or -1 when it isn't turned down.
	 */
	private int saved = -1;
	/**
	 * The game tick until which the music keeps being put back as the game's songs change, or -1.
	 */
	private int restoreUntilTick = -1;
	private int restoreMidi;

	GameMusic(Client client)
	{
		this.client = client;
	}

	/**
	 * Call every frame while a replacement plays.
	 */
	void keepDown()
	{
		restoreUntilTick = -1;
		int setting = client.getMusicVolume();
		if (setting == 0)
		{
			return; // The player muted music themselves; there's nothing to turn down
		}
		if (setting != TURNED_DOWN)
		{
			saved = setting;
		}
		client.setMusicVolume(TURNED_DOWN);
	}

	/**
	 * Call every frame while no replacement plays: puts the music back once after a replacement, then again as the
	 * game's songs change for a few seconds after.
	 */
	void keepUp()
	{
		restore();
		if (restoreUntilTick < 0)
		{
			return;
		}
		int midi = midiPlaying();
		boolean last = client.getTickCount() > restoreUntilTick;
		if (midi != restoreMidi || last)
		{
			restoreMidi = midi;
			client.setMusicVolume(client.getMusicVolume());
		}
		if (last)
		{
			restoreUntilTick = -1;
		}
	}

	/**
	 * Puts the music back to the player's setting if it was turned down, picking up any change made in the settings
	 * meanwhile. Only if the setting somehow reads as turned down, the one from before is used.
	 */
	void restore()
	{
		if (saved < 0)
		{
			return;
		}
		int setting = client.getMusicVolume();
		client.setMusicVolume(setting == TURNED_DOWN ? saved : setting);
		saved = -1;
		restoreUntilTick = client.getTickCount() + RESTORE_TICKS;
		restoreMidi = midiPlaying();
	}

	/**
	 * Which of the game's songs are playing, as a hash: only compared, to see when they change.
	 */
	private int midiPlaying()
	{
		int hash = 1;
		for (MidiRequest request : client.getActiveMidiRequests())
		{
			hash = hash * 31 + request.getArchiveId() * 2 + (request.isJingle() ? 1 : 0);
		}
		return hash;
	}
}
