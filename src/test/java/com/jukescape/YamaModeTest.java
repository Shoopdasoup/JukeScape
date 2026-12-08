package com.jukescape;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.runelite.api.Client;
import net.runelite.api.IndexedObjectSet;
import net.runelite.api.NPC;
import net.runelite.api.WorldView;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.NpcID;
import net.runelite.api.widgets.Widget;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Yama phases mode, replaying the signals of a real duo kill from 2026-11-11, with the fades back from the Judges,
 * throne music, and plugins started mid-fight.
 */
public class YamaModeTest
{
	private static final String SIGN_HERE = "Sign Here";

	private int tick;
	private int fight;
	private int judge;
	/**
	 * Yama's health bar as ratio/120, -1 for no bar, or null for Yama not in the scene.
	 */
	private Integer ratio;
	/**
	 * The fade overlay's black layer opacity (0 is black), or null with no overlay.
	 */
	private Integer fade;

	private final NPC yama = TestSupport.fake(NPC.class, (p, m, a) ->
		m.getName().equals("getId") ? NpcID.YAMA : m.getName().equals("getHealthRatio") ? ratio
			: m.getName().equals("getHealthScale") ? (Object) 120 : null);
	@SuppressWarnings("unchecked")
	private final IndexedObjectSet<NPC> npcs = TestSupport.fake(IndexedObjectSet.class, (p, m, a) ->
		m.getName().equals("iterator") ? (ratio == null ? Collections.<NPC>emptyList() : List.of(yama)).iterator() : null);
	private final WorldView view = TestSupport.fake(WorldView.class, (p, m, a) -> m.getName().equals("npcs") ? npcs : null);
	private final Widget overlay = TestSupport.fake(Widget.class, (p, m, a) -> null);
	private final Widget fader = TestSupport.fake(Widget.class, (p, m, a) -> m.getName().equals("getOpacity") ? fade : null);
	private final Client client = TestSupport.fake(Client.class, (p, m, args) ->
	{
		switch (m.getName())
		{
			case "getVarbitValue":
				return (int) args[0] == YamaMode.FIGHT_VARBIT ? fight : (int) args[0] == YamaMode.JUDGE_VARBIT ? judge : 0;
			case "getTickCount":
				return tick;
			case "getTopLevelWorldView":
				return view;
			case "getWidget":
				if (args.length == 1 && fade != null)
				{
					int id = (int) args[0];
					return id == InterfaceID.FadeOverlay.UNIVERSE ? overlay : id == InterfaceID.FadeOverlay.FADER ? fader : null;
				}
				return null;
			default:
				return null;
		}
	});

	private AudioEngine engine;
	private Library library;
	private Path song;
	/**
	 * The mode last replayed, and whether the player left since: the client asks every frame, so the ticks between
	 * steps are filled in with the state before, unless the player was away.
	 */
	private YamaMode filling;
	private boolean away;

	@Before
	public void setUp() throws Exception
	{
		TestSupport.cleanLibrary();
		song = TestSupport.tone(Files.createTempDirectory("yama").resolve("a.wav"), 440, 48000, 1, 0.2);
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

	private Library.Entry signHere(String... songs) throws Exception
	{
		for (String name : songs)
		{
			library.install(SIGN_HERE, song, false, name, true);
		}
		library.setMode(SIGN_HERE, "yama");
		return library.get(SIGN_HERE);
	}

	@Test
	public void offeredOnSignHereOnly()
	{
		assertTrue(BossMode.forTrack("Sign Here").stream().anyMatch(m -> m.id().equals("yama")));
		assertTrue(BossMode.forTrack("The Doom").stream().noneMatch(m -> m.id().equals("yama")));
	}

	@Test
	public void partsAreNamedInLabels() throws Exception
	{
		Library.Entry e = signHere("P1", "J1", "P2", "J2", "P3");
		assertTrue(e.bossMode instanceof YamaMode);
		assertEquals(List.of("Phase 1", "Judge 1", "Phase 2", "Judge 2", "Phase 3"), labels(e));

		spec("J1", "2, 4");
		spec("P1", "1, 3, 5");
		e = library.get(SIGN_HERE);
		assertEquals("Phase 1, Phase 2 & Phase 3", SlotPlan.label(0, e));
		assertEquals("Judge 1 & Judge 2", SlotPlan.label(1, e));
		assertEquals("J1", TestSupport.names(SlotPlan.songsFor(YamaMode.JUDGE_1, e)));
		assertEquals("P1, P2", TestSupport.names(SlotPlan.songsFor(YamaMode.PHASE_2, e)));

		spec("J1", "1-5");
		spec("P1", "3-5");
		e = library.get(SIGN_HERE);
		assertEquals("All parts", SlotPlan.label(1, e));
		assertEquals("Phase 2 to Phase 3", SlotPlan.label(0, e));

		spec("J1", "");
		spec("P1", "");
		library.install(SIGN_HERE, song, false, "Extra", true);
		assertEquals("a sixth song has no part", "Unused", SlotPlan.label(5, library.get(SIGN_HERE)));
	}

	@Test
	public void songsSharingAPartCanBeShuffled() throws Exception
	{
		Library.Entry e = signHere("P1", "J1");
		assertTrue(e.bossMode.options().contains(YamaMode.SHARED));
		assertEquals("Same-part songs", YamaMode.SHARED.label);
		assertTrue(!e.bossMode.shuffleShared(e));
		library.setOption(SIGN_HERE, BossMode.SHARED_KEY, BossMode.SHARED_SHUFFLE);
		e = library.get(SIGN_HERE);
		assertTrue(e.bossMode.shuffleShared(e));
	}

	@Test
	public void partZeroIsOnlyAllowedWhereNumbersStartAtZero()
	{
		assertTrue(rejects("0", 1));
		assertTrue(!rejects("0", 0));
		assertTrue(rejects("4-2", 0));
	}

	@Test
	public void throneMusicShiftsOnlyUnlistedSongs() throws Exception
	{
		// The user's MVC profile: two songs placed by position, two by list
		signHere("P1", "J1", "P2", "J2");
		spec("P2", "3-4");
		spec("J2", "5");
		library.setOption(SIGN_HERE, YamaMode.THRONE.key, YamaMode.THRONE_ON);
		Library.Entry e = library.get(SIGN_HERE);
		assertEquals("Throne", SlotPlan.label(0, e));
		assertEquals("J1 also carries into Judge 1, which nothing lists", "Phase 1 & Judge 1", SlotPlan.label(1, e));
		assertEquals("Phase 2 & Judge 2", SlotPlan.label(2, e));
		assertEquals("Phase 3", SlotPlan.label(3, e));
		assertEquals("P1", TestSupport.names(SlotPlan.songsFor(YamaMode.THRONE_SLOT, e)));

		spec("P1", "0");
		spec("J1", "1-5");
		e = library.get(SIGN_HERE);
		assertEquals("Throne", SlotPlan.label(0, e));
		assertEquals("Phase 1 to Phase 3", SlotPlan.label(1, e));

		library.setOption(SIGN_HERE, YamaMode.THRONE.key, YamaMode.THRONE_OFF);
		assertEquals("a throne-only song is unused without throne music", "Unused", SlotPlan.label(0, library.get(SIGN_HERE)));
	}

	/**
	 * The logged kill, tick by tick, without throne music.
	 */
	@Test
	public void loggedKill() throws Exception
	{
		Library.Entry e = signHere("P1", "J1", "P2", "J2", "P3");
		YamaMode mode = new YamaMode();
		play(mode, e, 85, 0, 0, null, YamaMode.PHASE_1, "arriving, Yama on his throne");
		play(mode, e, 122, 0, 0, 120, YamaMode.PHASE_1, "Yama standing up");
		play(mode, e, 124, 1, 0, 120, YamaMode.PHASE_1, "fight started");
		play(mode, e, 200, 1, 0, 80, YamaMode.PHASE_1, "phase 1, two thirds health");
		play(mode, e, 222, 1, 0, 75, YamaMode.PHASE_1, "Begone, fading out");
		fade = 0;
		play(mode, e, 224, 1, 1, 75, YamaMode.JUDGE_1, "at the first Judge, screen black");
		fade = null;
		play(mode, e, 240, 1, 1, -1, YamaMode.JUDGE_1, "first Judge, Yama's bar gone");
		returnFromJudge(mode, e, 277, YamaMode.JUDGE_1, YamaMode.PHASE_2, "first");
		play(mode, e, 300, 1, 0, 65, YamaMode.PHASE_2, "phase 2");
		play(mode, e, 395, 1, 0, 39, YamaMode.PHASE_2, "phase 2, one third health");
		play(mode, e, 404, 1, 1, 39, YamaMode.JUDGE_2, "at the second Judge");
		returnFromJudge(mode, e, 447, YamaMode.JUDGE_2, YamaMode.PHASE_3, "second");
		play(mode, e, 500, 1, 0, 10, YamaMode.PHASE_3, "phase 3");
		play(mode, e, 537, 0, 0, 0, YamaMode.PHASE_3, "killed: the last song keeps going");
		play(mode, e, 560, 0, 0, null, YamaMode.PHASE_3, "looting");
		away = true; // Teleported out: the track changes, so the mode isn't asked
		play(mode, e, 865, 0, 0, null, YamaMode.PHASE_1, "back for another kill");
		play(mode, e, 900, 1, 0, 120, YamaMode.PHASE_1, "second fight");
		play(mode, e, 950, 1, 1, 75, YamaMode.JUDGE_1, "second fight, first Judge");
		play(mode, e, 960, 1, 0, 70, YamaMode.JUDGE_1, "Judge dead, no fade seen yet");
		play(mode, e, 971, 1, 0, 70, YamaMode.PHASE_2, "phase 2 once waiting for the fade times out");
		play(mode, e, 980, 1, 1, 39, YamaMode.JUDGE_2, "second fight, second Judge");
		returnFromJudge(mode, e, 990, YamaMode.JUDGE_2, YamaMode.PHASE_3, "second fight's second");
		play(mode, e, 1010, 0, 0, 0, YamaMode.PHASE_3, "second kill");
		play(mode, e, 1030, 1, 0, 120, YamaMode.PHASE_1, "a third fight straight away");
	}

	@Test
	public void throneMusic() throws Exception
	{
		signHere("T", "P1", "J1", "P2", "J2", "P3");
		library.setOption(SIGN_HERE, YamaMode.THRONE.key, YamaMode.THRONE_ON);
		Library.Entry on = library.get(SIGN_HERE);
		YamaMode mode = new YamaMode();
		play(mode, on, 85, 0, 0, null, YamaMode.THRONE_SLOT, "arriving");
		play(mode, on, 122, 0, 0, 120, YamaMode.THRONE_SLOT, "Yama standing up");
		play(mode, on, 124, 1, 0, 120, YamaMode.PHASE_1, "fight started");
		play(mode, on, 224, 1, 1, 75, YamaMode.JUDGE_1, "first Judge");
		returnFromJudge(mode, on, 277, YamaMode.JUDGE_1, YamaMode.PHASE_2, "first");
		play(mode, on, 404, 1, 1, 39, YamaMode.JUDGE_2, "second Judge");
		returnFromJudge(mode, on, 447, YamaMode.JUDGE_2, YamaMode.PHASE_3, "second");
		play(mode, on, 537, 0, 0, 0, YamaMode.THRONE_SLOT, "killed: back to the throne song");
		play(mode, on, 600, 1, 0, 120, YamaMode.PHASE_1, "fighting again");
		play(mode, on, 700, 0, 0, 0, YamaMode.THRONE_SLOT, "second kill");

		library.setOption(SIGN_HERE, YamaMode.THRONE.key, YamaMode.THRONE_OFF);
		play(mode, library.get(SIGN_HERE), 710, 0, 0, 0, YamaMode.THRONE_SLOT, "turned off on the throne: the song carries on");
	}

	@Test
	public void midFightStartsUseTheHealthBar() throws Exception
	{
		Library.Entry e = signHere("P1", "J1", "P2", "J2", "P3");
		play(new YamaMode(), e, 50, 1, 1, 40, YamaMode.JUDGE_2, "at the second Judge");
		play(new YamaMode(), e, 50, 1, 1, 74, YamaMode.JUDGE_1, "at the first Judge");
		play(new YamaMode(), e, 50, 1, 1, null, YamaMode.JUDGE_1, "at a Judge, Yama unseen");
		play(new YamaMode(), e, 50, 1, 0, 50, YamaMode.PHASE_2, "in phase 2");
		play(new YamaMode(), e, 50, 1, 0, 15, YamaMode.PHASE_3, "in phase 3");
	}

	/**
	 * The Judge dies at {@code t}: the var clears at once, then the screen fades to black and back in, as logged. The
	 * song must change only as it fades in.
	 */
	private void returnFromJudge(YamaMode mode, Library.Entry e, int t, int judgeSlot, int next, String which)
	{
		play(mode, e, t, 1, 0, -1, judgeSlot, which + " Judge dead: still its song");
		fade = 200;
		play(mode, e, t + 1, 1, 0, -1, judgeSlot, which + " Judge: fading out");
		fade = 60;
		play(mode, e, t + 2, 1, 0, -1, judgeSlot, which + " Judge: nearly black");
		fade = 0;
		play(mode, e, t + 3, 1, 0, -1, judgeSlot, which + " Judge: black");
		play(mode, e, t + 4, 1, 0, -1, judgeSlot, which + " Judge: black, moved back to Yama");
		fade = 150;
		play(mode, e, t + 5, 1, 0, -1, next, which + " Judge: fading in on Yama");
		fade = null;
		play(mode, e, t + 6, 1, 0, -1, next, which + " Judge: faded in");
	}

	private void play(YamaMode mode, Library.Entry e, int t, int f, int j, Integer r, int want, String what)
	{
		if (mode == filling && !away)
		{
			for (int between = tick + 1; between < t; between++)
			{
				tick = between;
				mode.activeSlot(client, e);
			}
		}
		filling = mode;
		away = false;
		tick = t;
		fight = f;
		judge = j;
		ratio = r;
		String message = "tick " + t + ", " + what;
		assertEquals(message, mode.slotName(want), mode.slotName(mode.activeSlot(client, e)));
		assertEquals(message + ", another frame", mode.slotName(want), mode.slotName(mode.activeSlot(client, e)));
	}

	private static boolean rejects(String spec, int min)
	{
		try
		{
			SlotPlan.parse(spec, min);
			return false;
		}
		catch (IllegalArgumentException e)
		{
			return true;
		}
	}

	private void spec(String songName, String spec) throws Exception
	{
		for (Path p : library.get(SIGN_HERE).files)
		{
			if (Library.songName(p).equals(songName))
			{
				library.setSlotSpec(SIGN_HERE, p, spec);
				return;
			}
		}
		fail("no song " + songName);
	}

	private static List<String> labels(Library.Entry e)
	{
		List<String> labels = new ArrayList<>();
		for (int i = 0; i < e.files.size(); i++)
		{
			labels.add(SlotPlan.label(i, e));
		}
		return labels;
	}
}
