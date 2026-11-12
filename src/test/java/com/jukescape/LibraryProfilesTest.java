package com.jukescape;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Collectors;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Profiles: several playlists per track, kept as folders inside the track's folder.
 */
public class LibraryProfilesTest
{
	private AudioEngine engine;
	private Library library;
	private Path a;
	private Path b;
	private Path c;

	@Before
	public void setUp() throws Exception
	{
		TestSupport.cleanLibrary();
		Path work = Files.createTempDirectory("profiles");
		a = TestSupport.tone(work.resolve("a.wav"), 440, 48000, 1, 0.3);
		b = TestSupport.tone(work.resolve("b.wav"), 550, 48000, 1, 0.3);
		c = TestSupport.tone(work.resolve("c.wav"), 660, 48000, 1, 0.3);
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

	@Test
	public void profilesOfAPlaylist() throws Exception
	{
		String t = "The Doom";
		library.install(t, a, false, "Abyss of Time", false);
		library.install(t, b, false, "Bravo", true);
		library.setShuffle(t, true);
		check(t, "Main", "[Main]", "[01 - Abyss of Time.wav, 02 - Bravo.wav]", false);

		String saved = library.createProfile(t, "Metal");
		assertEquals("Metal", saved);
		check(t, "Metal", "[Main, Metal]", "[]", true);
		assertTrue("Main kept its shuffle", Files.exists(Library.DIR.resolve("The Doom/Main/.shuffle")));
		assertFalse("no songs left in the track folder", Files.exists(Library.DIR.resolve("The Doom/01 - Abyss of Time.wav")));

		library.install(t, c, false, "Charlie", true);
		check(t, "Metal", "[Main, Metal]", "[01 - Charlie.wav]", true);
		library.switchProfile(t, "main");
		check(t, "Main", "[Main, Metal]", "[01 - Abyss of Time.wav, 02 - Bravo.wav]", true);
		assertTrue("Main still shuffles", library.get(t).shuffle);

		library.renameProfile(t, "Main", "Remixes");
		check(t, "Remixes", "[Metal, Remixes]", "[01 - Abyss of Time.wav, 02 - Bravo.wav]", true);
		library.switchProfile(t, "Metal");
		library.install(t, a, false, "Replaced", false);
		check(t, "Metal", "[Metal, Remixes]", "[01 - Replaced.wav]", true);
		library.switchProfile(t, "Remixes");
		check(t, "Remixes", "[Metal, Remixes]", "[01 - Abyss of Time.wav, 02 - Bravo.wav]", true);

		library.renameProfile(t, "Metal", "metal");
		check(t, "Remixes", "[metal, Remixes]", "[01 - Abyss of Time.wav, 02 - Bravo.wav]", true);
		library.switchProfile(t, "metal");
		library.removeSong(library.get(t).files.get(0));
		check(t, "metal", "[metal, Remixes]", "[]", true);
		library.deleteProfile(t, "metal");
		check(t, "Remixes", "[Remixes]", "[01 - Abyss of Time.wav, 02 - Bravo.wav]", true);

		rejected(() -> library.createProfile(t, "REMIXES"));
		rejected(() -> library.createProfile(t, " .. "));
		rejected(() -> library.switchProfile(t, "Nope"));
		assertEquals("unsafe characters are replaced", "Boss_ phase 2_", library.createProfile(t, "Boss: phase 2?"));
	}

	@Test
	public void profilesWhileItPlays() throws Exception
	{
		org.junit.Assume.assumeTrue("needs a sound output", TestSupport.canPlay());
		String t = "The Doom";
		library.install(t, a, false, "Abyss of Time", false);
		library.install(t, b, false, "Bravo", true);
		engine.play(library.get(t).files, true);
		Thread.sleep(200);
		library.createProfile(t, "Metal");
		library.switchProfile(t, "Main");
		engine.play(library.get(t).files, true);
		Thread.sleep(200);
		library.renameProfile(t, "Main", "Remixes");
		check(t, "Remixes", "[Metal, Remixes]", "[01 - Abyss of Time.wav, 02 - Bravo.wav]", true);
	}

	@Test
	public void aSingleFileTrackGetsProfiles() throws Exception
	{
		// The original plugin's layout: one file named after the track
		Files.createDirectories(Library.DIR);
		Files.copy(a, Library.DIR.resolve("Sea Shanty 2.wav"));
		library.rescan();
		check("Sea Shanty 2", "Main", "[Main]", "[Sea Shanty 2.wav]", false);
		library.createProfile("Sea Shanty 2", "Pirate");
		check("Sea Shanty 2", "Pirate", "[Main, Pirate]", "[]", true);
		library.switchProfile("Sea Shanty 2", "Main");
		check("Sea Shanty 2", "Main", "[Main, Pirate]", "[01 - Sea Shanty 2.wav]", true);
	}

	@Test
	public void renamingAndDeletingTheOnlyProfile() throws Exception
	{
		library.install("Harmony", b, false, "Calm", false);
		library.renameProfile("Harmony", "Main", "Chill");
		check("Harmony", "Chill", "[Chill]", "[01 - Calm.wav]", true);
		library.deleteProfile("Harmony", "Chill");
		assertNull("deleting the last profile removes the track", library.get("Harmony"));
		assertFalse(Files.exists(Library.DIR.resolve("Harmony")));
	}

	@Test
	public void handMadeFolders() throws Exception
	{
		// Songs directly in the folder plus a profile folder
		Path hand = Library.DIR.resolve("Hand Made");
		Files.createDirectories(hand.resolve("Alt"));
		Files.copy(a, hand.resolve("01 - Root.wav"));
		Files.copy(b, hand.resolve("Alt/01 - Alt song.wav"));
		library.rescan();
		check("Hand Made", "Main", "[Alt, Main]", "[01 - Root.wav]", true);
		library.switchProfile("Hand Made", "Alt");
		check("Hand Made", "Alt", "[Alt, Main]", "[01 - Alt song.wav]", true);
		assertTrue("root songs moved into Main", Files.exists(hand.resolve("Main/01 - Root.wav")));
		library.remove("Hand Made");
		assertFalse("removing deletes every profile", Files.exists(hand));
	}

	private void check(String track, String profile, String profiles, String songs, boolean layered)
	{
		Library.Entry e = library.get(track);
		String got = e == null ? "missing" : e.profile + " " + e.profiles + " "
			+ e.files.stream().map(p -> p.getFileName().toString()).collect(Collectors.toList()) + " layered=" + e.layered;
		assertEquals(profile + " " + profiles + " " + songs + " layered=" + layered, got);
	}

	private interface Io
	{
		void run() throws Exception;
	}

	private static void rejected(Io io)
	{
		try
		{
			io.run();
			fail("should have been rejected");
		}
		catch (Exception expected)
		{
			assertFalse(String.valueOf(expected.getMessage()).isEmpty());
		}
	}
}
