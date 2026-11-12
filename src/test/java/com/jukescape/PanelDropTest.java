package com.jukescape;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import javax.swing.SwingUtilities;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Dropping files, folders and links onto a track in the side panel.
 */
public class PanelDropTest
{
	private static final String TRACK = "Harmony";

	private final List<String> chats = new ArrayList<>();
	private final List<String> linkDrops = new ArrayList<>();
	private Path work;
	private AudioEngine engine;
	private Library library;
	private ExecutorService io;
	private JukeScapePanel panel;
	private Method dropped;

	@Before
	public void setUp() throws Exception
	{
		Assume.assumeFalse("needs a display for the panel", GraphicsEnvironment.isHeadless());
		TestSupport.cleanLibrary();
		work = Files.createTempDirectory("drop");
		engine = new AudioEngine(p -> { });
		engine.setVolume(0f);
		library = new Library(engine);
		library.rescan();
		library.install(TRACK, TestSupport.tone(work.resolve("existing.wav"), 440, 48000, 1, 0.2), false, "Existing", false);

		io = Executors.newSingleThreadExecutor();
		JukeScapePlugin plugin = new JukeScapePlugin()
		{
			@Override
			public void chat(String message)
			{
				chats.add(message);
			}
		};
		TestSupport.set(plugin, JukeScapePlugin.class, "executor", io);
		TestSupport.set(plugin, JukeScapePlugin.class, "library", library);
		plugin.addReplacementSource(new ReplacementSource()
		{
			@Override
			public String label()
			{
				return "A YouTube link";
			}

			@Override
			public void choose(String t, boolean add)
			{
			}

			@Override
			public boolean accepts(String text)
			{
				return text.contains("youtube.com/watch");
			}

			@Override
			public void drop(String t, String text, Component parent)
			{
				linkDrops.add(t + " <- " + text);
			}
		});

		JukeScapePanel[] made = new JukeScapePanel[1];
		SwingUtilities.invokeAndWait(() -> made[0] = new JukeScapePanel(plugin, library, engine));
		panel = made[0];
		dropped = JukeScapePanel.class.getDeclaredMethod("dropped", Library.Entry.class, Transferable.class);
		dropped.setAccessible(true);
	}

	@After
	public void tearDown()
	{
		if (engine != null)
		{
			engine.shutdown();
			io.shutdownNow();
		}
	}

	private boolean drop(Transferable t) throws Exception
	{
		return (boolean) dropped.invoke(panel, library.get(TRACK), t);
	}

	@Test
	public void filesAndFoldersAreAddedInNameOrder() throws Exception
	{
		Path bravo = TestSupport.tone(work.resolve("Bravo.wav"), 550, 48000, 1, 0.2);
		Path alpha = TestSupport.tone(work.resolve("alpha.wav"), 440, 48000, 1, 0.2);
		Path notes = Files.write(work.resolve("notes.txt"), "not audio".getBytes());
		Path broken = Files.write(work.resolve("Broken.mp3"), "not really an mp3".getBytes());
		Path album = work.resolve("Album");
		TestSupport.tone(album.resolve("02 - Second.wav"), 660, 48000, 1, 0.2);
		TestSupport.tone(album.resolve("01 - First.wav"), 330, 48000, 1, 0.2);
		Files.write(album.resolve("cover.jpg"), "x".getBytes());

		assertTrue(drop(files(bravo, notes, alpha, broken, album)));
		io.shutdown();
		assertTrue(io.awaitTermination(30, TimeUnit.SECONDS));

		String songs = library.get(TRACK).files.stream().map(Library::songName).collect(Collectors.joining(", "));
		assertEquals("Existing, First, Second, alpha, Bravo", songs);
		assertTrue("the broken mp3 is reported by its own name: " + chats, chats.stream().anyMatch(c ->
			c.startsWith("Couldn't add Broken.mp3") && !c.contains(".tmp-")));
		assertTrue("the summary counts only what was added: " + chats, chats.stream().anyMatch(c -> c.startsWith("Added 4 songs to Harmony")));
	}

	@Test
	public void linksGoToTheSourceThatTakesThem() throws Exception
	{
		assertTrue(drop(text("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL123")));
		assertEquals(1, linkDrops.size());
		assertTrue(linkDrops.get(0).startsWith("Harmony <- https://www.youtube.com/watch"));

		Path shortcut = Files.write(work.resolve("Video.url"),
			"[InternetShortcut]\r\nURL=https://www.youtube.com/watch?v=dQw4w9WgXcQ\r\n".getBytes());
		assertTrue("a browser shortcut's link is used", drop(files(shortcut)));
		assertTrue(linkDrops.get(1).endsWith("watch?v=dQw4w9WgXcQ"));
	}

	@Test
	public void nothingUsableIsRefused() throws Exception
	{
		assertFalse(drop(text("just some words")));
		assertFalse(drop(files(Files.write(work.resolve("notes.txt"), "not audio".getBytes()))));
	}

	private static Transferable files(Path... paths)
	{
		List<File> list = new ArrayList<>();
		for (Path p : paths)
		{
			list.add(p.toFile());
		}
		return transferable(Map.of(DataFlavor.javaFileListFlavor, list));
	}

	private static Transferable text(String s)
	{
		return transferable(Map.of(DataFlavor.stringFlavor, s));
	}

	private static Transferable transferable(Map<DataFlavor, Object> data)
	{
		return new Transferable()
		{
			@Override
			public DataFlavor[] getTransferDataFlavors()
			{
				return data.keySet().toArray(new DataFlavor[0]);
			}

			@Override
			public boolean isDataFlavorSupported(DataFlavor flavor)
			{
				return data.containsKey(flavor);
			}

			@Override
			public Object getTransferData(DataFlavor flavor)
			{
				return data.get(flavor);
			}
		};
	}
}
