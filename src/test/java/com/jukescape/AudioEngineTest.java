package com.jukescape;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.Assume;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Crossfading between songs, and the mixing maths behind it.
 */
public class AudioEngineTest
{
	private interface Check
	{
		boolean ok() throws Exception;
	}

	@Test
	public void crossfades() throws Exception
	{
		Assume.assumeTrue("needs a sound output", TestSupport.canPlay());
		Path work = Files.createTempDirectory("crossfade");
		Path a = TestSupport.tone(work.resolve("a48.wav"), 440, 48000, 2, 3);
		Path b = TestSupport.tone(work.resolve("b48.wav"), 660, 48000, 2, 3);
		Path c = TestSupport.tone(work.resolve("c44.wav"), 550, 44100, 2, 3);
		AudioEngine engine = new AudioEngine(p -> { });
		try
		{
			engine.setVolume(0f);
			engine.setFadeMs(800);
			engine.play(List.of(a), false);
			Thread.sleep(500);
			assertEquals(a, engine.currentSong());

			long start = System.nanoTime();
			engine.play(List.of(b), false);
			Thread.sleep(60);
			assertEquals("b starts right away", b, engine.currentSong());
			assertEquals("a fades out underneath", a, get(engine, "outgoingPath"));
			waitFor(() -> get(engine, "outgoingPath") == null, 3000);
			long ms = (System.nanoTime() - start) / 1_000_000;
			assertTrue("a faded for about 800 ms, took " + ms, ms >= 600 && ms <= 1500);

			// Different sample rates can't be mixed, so the old song fades out first
			engine.play(List.of(c), false);
			Thread.sleep(60);
			assertEquals(b, engine.currentSong());
			assertNull(get(engine, "outgoingPath"));
			waitFor(() -> c.equals(engine.currentSong()), 3000);
			assertEquals(c, engine.currentSong());

			engine.play(List.of(a), false);
			waitFor(() -> a.equals(engine.currentSong()), 3000);
			Thread.sleep(300);
			engine.play(List.of(b), false);
			Thread.sleep(60);
			engine.release(a);
			assertNull("releasing the song fading out closes it", get(engine, "outgoingPath"));

			engine.play(List.of(a, b), false);
			waitFor(() -> a.equals(engine.currentSong()), 3000);
			Thread.sleep(300);
			engine.skip();
			waitFor(() -> b.equals(engine.currentSong()), 1000);
			assertEquals("skip crossfades into the next song", b, engine.currentSong());
			assertEquals(a, get(engine, "outgoingPath"));
		}
		finally
		{
			engine.shutdown();
		}
	}

	@Test
	public void mixing() throws Exception
	{
		AudioEngine m = new AudioEngine(p -> { });
		try
		{
			m.setFadeMs(1_000_000);
			m.setVolume(1f);
			setFloat(m, "gain", 1f);
			setFloat(m, "fade", 1f);
			setFloat(m, "outFade", 1f);
			Method mix = AudioEngine.class.getDeclaredMethod("mix", byte[].class, int.class, int.class, int.class, float.class, float.class);
			mix.setAccessible(true);
			byte[] outgoing = (byte[]) get(m, "outBuf");

			byte[] buf = samples(1000, 30000, -30000, 500);
			System.arraycopy(samples(2000, 30000, -30000, -500), 0, outgoing, 0, 8);
			mix.invoke(m, buf, 8, 8, 2, 48000f, 1f);
			assertEquals("full-volume mix adds the songs and clips instead of wrapping",
				List.of(3000, 32767, -32768, 0), List.of(s(buf, 0), s(buf, 2), s(buf, 4), s(buf, 6)));

			setFloat(m, "fade", 0.5f);
			setFloat(m, "outFade", 0.5f);
			buf = samples(10000, 10000, 10000, 10000);
			System.arraycopy(samples(10000, 10000, 10000, 10000), 0, outgoing, 0, 8);
			mix.invoke(m, buf, 8, 8, 2, 48000f, 1f);
			assertTrue("halfway, the equal-power curve keeps the loudness up (2 x sin 45 x 10000 = 14142), got " + s(buf, 0),
				Math.abs(s(buf, 0) - 14142) <= 2);
		}
		finally
		{
			m.shutdown();
		}
	}

	private static void waitFor(Check check, long ms) throws Exception
	{
		long end = System.currentTimeMillis() + ms;
		while (!check.ok() && System.currentTimeMillis() < end)
		{
			Thread.sleep(20);
		}
	}

	private static Object get(AudioEngine engine, String field) throws ReflectiveOperationException
	{
		Field f = AudioEngine.class.getDeclaredField(field);
		f.setAccessible(true);
		return f.get(engine);
	}

	private static void setFloat(AudioEngine engine, String field, float value) throws ReflectiveOperationException
	{
		Field f = AudioEngine.class.getDeclaredField(field);
		f.setAccessible(true);
		f.setFloat(engine, value);
	}

	private static byte[] samples(int... values)
	{
		byte[] b = new byte[values.length * 2];
		for (int i = 0; i < values.length; i++)
		{
			b[2 * i] = (byte) values[i];
			b[2 * i + 1] = (byte) (values[i] >> 8);
		}
		return b;
	}

	private static int s(byte[] b, int i)
	{
		return (short) (b[i] & 0xff | b[i + 1] << 8);
	}
}
