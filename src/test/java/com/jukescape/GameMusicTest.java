package com.jukescape;

import java.util.ArrayList;
import java.util.List;
import net.runelite.api.Client;
import net.runelite.api.MidiRequest;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

/**
 * Turning the game's own music down under a replacement and back up after, against a stand-in client that behaves as
 * the real one was found to: setting the volume only reaches the songs playing, and reading it gives the player's
 * setting.
 */
public class GameMusicTest
{
	private int tick;
	private int setting = 75;
	private final List<MidiRequest> playing = new ArrayList<>();
	/**
	 * Every volume the game's songs were set to.
	 */
	private final List<Integer> applied = new ArrayList<>();
	private final Client client = TestSupport.fake(Client.class, (p, m, args) ->
	{
		switch (m.getName())
		{
			case "getMusicVolume":
				return setting;
			case "setMusicVolume":
				applied.add((int) args[0]);
				return null;
			case "getActiveMidiRequests":
				return new ArrayList<>(playing);
			case "getTickCount":
				return tick;
			default:
				return null;
		}
	});
	private final GameMusic music = new GameMusic(client);

	private static MidiRequest song(int archive)
	{
		return TestSupport.fake(MidiRequest.class, (p, m, a) -> m.getName().equals("getArchiveId") ? (Object) archive : null);
	}

	@Test
	public void staysDownEveryFrameWhileAReplacementPlays()
	{
		// The game puts its songs back to the setting when its interface changes, so this repeats every frame
		music.keepDown();
		music.keepDown();
		assertEquals(List.of(GameMusic.TURNED_DOWN, GameMusic.TURNED_DOWN), applied);
	}

	@Test
	public void leftAloneWhenThePlayerMutedMusic()
	{
		setting = 0;
		music.keepDown();
		music.keepUp();
		assertEquals(List.of(), applied);
	}

	@Test
	public void nothingToPutBackIfNeverTurnedDown()
	{
		for (tick = 0; tick < 20; tick++)
		{
			music.keepUp();
		}
		assertEquals(List.of(), applied);
	}

	/**
	 * Bane of Ashihama (replaced) to 7th Realm, as logged: the old song fades out and the new one starts a tick or
	 * so later, and has to be put back up then too.
	 */
	@Test
	public void putBackAgainAsTheNextSongStarts()
	{
		playing.add(song(663));
		tick = 16;
		music.keepDown();
		applied.clear();

		music.keepUp();
		assertEquals("put back at once", List.of(75), applied);
		music.keepUp();
		assertEquals("only once while nothing changes", List.of(75), applied);

		tick = 17;
		playing.add(song(496)); // 7th Realm starts while Bane fades
		music.keepUp();
		tick = 19;
		playing.remove(0); // Bane gone
		music.keepUp();
		assertEquals(List.of(75, 75, 75), applied);

		tick = 16 + GameMusic.RESTORE_TICKS + 1;
		music.keepUp();
		assertEquals("once more at the end", List.of(75, 75, 75, 75), applied);
		tick += 10;
		playing.add(song(100));
		music.keepUp();
		assertEquals("and then it stops watching", 4, applied.size());
	}

	@Test
	public void picksUpASettingChangedMeanwhile()
	{
		music.keepDown();
		setting = 40;
		applied.clear();
		music.keepUp();
		assertEquals(List.of(40), applied);
	}

	@Test
	public void usesTheSettingFromBeforeIfItReadsAsTurnedDown()
	{
		music.keepDown();
		setting = GameMusic.TURNED_DOWN;
		applied.clear();
		music.restore();
		assertEquals(List.of(75), applied);
	}

	@Test
	public void aNewReplacementStopsThePuttingBack()
	{
		music.keepDown();
		music.keepUp();
		music.keepDown();
		applied.clear();
		playing.add(song(496));
		setting = 75;
		music.keepDown();
		assertEquals("turned down, not up", List.of(GameMusic.TURNED_DOWN), applied);
	}
}
