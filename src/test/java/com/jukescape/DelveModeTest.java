package com.jukescape;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Delve mode and the delve lists shared by every boss mode, replaying a real descent from the 2026-11-08 run.
 */
public class DelveModeTest
{
	private static final String DOOM = "The Doom";

	private int varp;
	private int tick;
	private boolean fading;
	private final Widget overlay = TestSupport.fake(Widget.class, (p, m, a) -> null);
	private final Client client = TestSupport.fake(Client.class, (proxy, method, args) ->
	{
		switch (method.getName())
		{
			case "getVarpValue":
				return (int) args[0] == DelveMode.LEVELS_CLEARED_VARP ? varp : 0;
			case "getTickCount":
				return tick;
			case "getWidget":
				// The overlay without its black layer: open but not seen clearing, as on the logged run
				return args.length == 1 && (int) args[0] == InterfaceID.FadeOverlay.UNIVERSE && fading ? overlay : null;
			default:
				return null;
		}
	});

	private AudioEngine engine;
	private Library library;
	private Path song;

	@Before
	public void setUp() throws Exception
	{
		TestSupport.cleanLibrary();
		Path work = Files.createTempDirectory("delve");
		song = TestSupport.tone(work.resolve("a.wav"), 440, 48000, 1, 0.2);
		engine = new AudioEngine(p -> { });
		engine.setVolume(0f);
		library = new Library(engine);
		library.rescan();
	}

	@After
	public void tearDown()
	{
		engine.shutdown();
	}

	private Library.Entry doom(String... songs) throws Exception
	{
		for (String name : songs)
		{
			library.install(DOOM, song, false, name, true);
		}
		library.setMode(DOOM, "delve");
		return library.get(DOOM);
	}

	@Test
	public void specsParseLikePageRanges()
	{
		assertEquals("1-4", SlotPlan.normalize("1-4"));
		assertEquals("1, 2, 4", SlotPlan.normalize("1,2 ,4"));
		assertEquals("9+", SlotPlan.normalize(" 9 + "));
		for (String bad : List.of("", "0", "4-2", "a", "1-", "-3", "1..4"))
		{
			try
			{
				SlotPlan.parse(bad, new DelveMode().firstNumber());
				fail("'" + bad + "' should be rejected");
			}
			catch (IllegalArgumentException expected)
			{
				assertFalse(expected.getMessage().isEmpty());
			}
		}
	}

	@Test
	public void songsDefaultToOneLevelEachAndTheLastCarriesOn() throws Exception
	{
		Library.Entry e = doom("Calm", "Rising", "Chaos", "Finale");
		assertEquals("1:Calm 2:Rising 3:Chaos 4:Finale 5:Finale 6:Finale 7:Finale 8:Finale 9:Finale 10:Finale", levels(e, 10));
		assertEquals("[Level 1, Level 2, Level 3, Level 4 onward]", labels(e));
	}

	@Test
	public void songsSpreadOverLevels() throws Exception
	{
		doom("Calm", "Rising", "Chaos", "Finale");
		spec("Calm", "1-2");
		spec("Rising", "3-4");
		spec("Chaos", "5,6");
		spec("Finale", "7+");
		Library.Entry e = library.get(DOOM);
		assertEquals("1:Calm 2:Calm 3:Rising 4:Rising 5:Chaos 6:Chaos 7:Finale 8:Finale 9:Finale 10:Finale", levels(e, 10));
		assertEquals("[Levels 1-2, Levels 3-4, Levels 5-6, Level 7 onward]", labels(e));
	}

	@Test
	public void gapsKeepThePreviousSongAndSharedLevelsTakeTurns() throws Exception
	{
		doom("Calm", "Rising", "Chaos", "Finale");
		spec("Calm", "2");
		spec("Rising", "1, 4");
		spec("Chaos", "9");
		spec("Finale", "9");
		Library.Entry e = library.get(DOOM);
		assertEquals("1:Rising 2:Calm 3:Calm 4:Rising 5:Rising 6:Rising 7:Rising 8:Rising 9:Chaos+Finale 10:Chaos+Finale",
			levels(e, 10));
		assertEquals("[Levels 2-3, Levels 1, 4-8, Level 9 onward, Level 9 onward]", labels(e));

		spec("Rising", "3");
		assertTrue("levels before the first listed one use the earliest listed song",
			levels(library.get(DOOM), 4).startsWith("1:Calm 2:Calm 3:Rising"));
	}

	@Test
	public void specsFollowTheirSong() throws Exception
	{
		doom("Calm", "Rising", "Chaos", "Finale");
		spec("Finale", "9");
		Library.Entry e = library.get(DOOM);
		library.moveSong(e.files.get(3), -3);
		e = library.get(DOOM);
		assertEquals("9", e.slotSpecs.get("Finale"));
		assertEquals("Finale", Library.songName(e.files.get(0)));
		library.removeSong(e.files.get(0));
		assertFalse("removing a song drops its levels", library.get(DOOM).slotSpecs.containsKey("Finale"));
		spec("Calm", "2");
		spec("Calm", null);
		assertFalse("clearing a song's levels", library.get(DOOM).slotSpecs.containsKey("Calm"));
	}

	@Test
	public void optionsMoveIntoAProfileWithTheSongs() throws Exception
	{
		doom("Calm", "Rising");
		spec("Rising", "3");
		assertEquals(DelveMode.SWITCH_ON_ARRIVAL, DelveMode.SWITCH.current(library.get(DOOM)).value);
		library.setOption(DOOM, "switch", DelveMode.SWITCH_ON_SPAWN);
		assertEquals(DelveMode.SWITCH_ON_SPAWN, DelveMode.SWITCH.current(library.get(DOOM)).value);
		library.createProfile(DOOM, "Other");
		library.switchProfile(DOOM, "Main");
		Library.Entry e = library.get(DOOM);
		assertNotNull(e.bossMode);
		assertTrue(e.slotSpecs.containsKey("Rising"));
		assertEquals(DelveMode.SWITCH_ON_SPAWN, e.options.get("switch"));
		assertTrue(Files.exists(Library.DIR.resolve("The Doom/Main/.slots")));
	}

	@Test
	public void songsSharingALevelCanBeShuffled() throws Exception
	{
		doom("Calm", "A", "B");
		spec("A", "5-7");
		spec("B", "5-7");
		Library.Entry e = library.get(DOOM);
		assertTrue(e.bossMode.options().contains(DelveMode.SHARED));
		assertEquals("Same-level songs", DelveMode.SHARED.label);
		assertEquals("in order by default", BossMode.SHARED_IN_ORDER, DelveMode.SHARED.current(e).value);
		assertFalse(e.bossMode.shuffleShared(e));
		assertEquals("A, B", TestSupport.names(SlotPlan.songsFor(5, e)));

		library.setOption(DOOM, BossMode.SHARED_KEY, BossMode.SHARED_SHUFFLE);
		e = library.get(DOOM);
		assertTrue(e.bossMode.shuffleShared(e));
		assertEquals("the same songs, just shuffled", "A, B", TestSupport.names(SlotPlan.songsFor(5, e)));
	}

	/**
	 * The descent from level 1 to 2, with ticks from the logged run.
	 */
	@Test
	public void descentChangesSongAsTheScreenFadesIn() throws Exception
	{
		Library.Entry e = doom("One", "Two", "Three");
		descend(e, true);
	}

	@Test
	public void descentChangesSongWhenTheDoomAppears() throws Exception
	{
		doom("One", "Two", "Three");
		library.setOption(DOOM, "switch", DelveMode.SWITCH_ON_SPAWN);
		descend(library.get(DOOM), false);
	}

	private void descend(Library.Entry e, boolean onArrival)
	{
		DelveMode mode = (DelveMode) e.bossMode;
		varp = 0;
		fading = false;
		step(mode, e, 145, "level 1 cleared", 1);
		fading = true;
		step(mode, e, 155, "Descend: the screen fades to black", 1);
		tick = 158;
		ChatMessage arrived = new ChatMessage();
		arrived.setType(ChatMessageType.GAMEMESSAGE);
		arrived.setMessage("@mes_hl_red@Delve level: 2</col>");
		mode.onChatMessage(arrived, client);
		step(mode, e, 158, "arrived, still black", 1);
		step(mode, e, 159, "still black", 1);
		fading = false;
		step(mode, e, 160, "the screen fades in", onArrival ? 2 : 1);
		step(mode, e, 162, "faded in", onArrival ? 2 : 1);
		varp = 1;
		step(mode, e, 163, "the Doom appears", 2);
		step(mode, e, 300, "fighting level 2", 2);
		varp = 0;
		step(mode, e, 400, "died", 1);
	}

	private void step(DelveMode mode, Library.Entry e, int t, String what, int level)
	{
		tick = t;
		assertEquals("tick " + t + ", " + what, level, mode.activeSlot(client, e) + 1);
	}

	private void spec(String songName, String spec) throws Exception
	{
		for (Path p : library.get(DOOM).files)
		{
			if (Library.songName(p).equals(songName))
			{
				library.setSlotSpec(DOOM, p, spec);
				return;
			}
		}
		fail("no song " + songName);
	}

	private static String levels(Library.Entry e, int upTo)
	{
		List<String> out = new ArrayList<>();
		for (int level = 1; level <= upTo; level++)
		{
			out.add(level + ":" + SlotPlan.songsFor(level - 1, e).stream().map(Library::songName).collect(Collectors.joining("+")));
		}
		return String.join(" ", out);
	}

	private static String labels(Library.Entry e)
	{
		List<String> out = new ArrayList<>();
		for (int i = 0; i < e.files.size(); i++)
		{
			out.add(SlotPlan.label(i, e));
		}
		return out.toString();
	}
}
