package com.jukescape;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import net.runelite.api.Client;

/**
 * Shared helpers: stand-ins for RuneLite's interfaces, test audio files, and the throwaway library folder.
 */
final class TestSupport
{
	private TestSupport()
	{
	}

	/**
	 * A stand-in for an interface, answering with {@code handler} and defaults (0, false, null) for anything it
	 * returns null for.
	 */
	@SuppressWarnings("unchecked")
	static <T> T fake(Class<T> type, InvocationHandler handler)
	{
		return (T) Proxy.newProxyInstance(Client.class.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) ->
		{
			Object result = handler.invoke(proxy, method, args);
			return result != null ? result : defaultFor(method);
		});
	}

	private static Object defaultFor(Method method)
	{
		Class<?> type = method.getReturnType();
		if (type == int.class)
		{
			return 0;
		}
		if (type == boolean.class)
		{
			return false;
		}
		if (type == long.class)
		{
			return 0L;
		}
		return null;
	}

	/**
	 * Empties the library folder, after checking it's the tests' own (see build.gradle).
	 */
	static void cleanLibrary() throws IOException
	{
		if (!Library.DIR.toString().contains("test-home"))
		{
			throw new IllegalStateException("tests must run through Gradle, which gives them their own folder, not "
				+ Library.DIR);
		}
		if (Files.exists(Library.DIR))
		{
			try (Stream<Path> files = Files.walk(Library.DIR))
			{
				for (Path p : files.sorted(Comparator.reverseOrder()).collect(Collectors.toList()))
				{
					Files.delete(p);
				}
			}
		}
	}

	/**
	 * Writes a sine tone as a 16-bit WAV file.
	 */
	static Path tone(Path file, double hz, float rate, int channels, double seconds) throws IOException
	{
		int frames = (int) (rate * seconds);
		byte[] pcm = new byte[frames * 2 * channels];
		for (int i = 0; i < frames; i++)
		{
			short v = (short) (Math.sin(2 * Math.PI * hz * i / rate) * 8000);
			for (int ch = 0; ch < channels; ch++)
			{
				pcm[(i * channels + ch) * 2] = (byte) v;
				pcm[(i * channels + ch) * 2 + 1] = (byte) (v >> 8);
			}
		}
		AudioFormat format = new AudioFormat(rate, 16, channels, true, false);
		Files.createDirectories(file.getParent());
		AudioSystem.write(new AudioInputStream(new ByteArrayInputStream(pcm), format, frames), AudioFileFormat.Type.WAVE,
			file.toFile());
		return file;
	}

	/**
	 * Whether this machine has a sound output to play through, which the audio engine needs.
	 */
	static boolean canPlay()
	{
		AudioFormat format = new AudioFormat(48000, 16, 2, true, false);
		try
		{
			SourceDataLine line = AudioSystem.getSourceDataLine(format);
			line.open(format);
			line.close();
			return true;
		}
		catch (Exception | LinkageError e)
		{
			return false;
		}
	}

	static String names(List<Path> songs)
	{
		return songs.stream().map(Library::songName).collect(Collectors.joining(", "));
	}

	static Object get(Object o, String field) throws ReflectiveOperationException
	{
		Field f = o.getClass().getDeclaredField(field);
		f.setAccessible(true);
		return f.get(o);
	}

	static void set(Object o, Class<?> declaring, String field, Object value) throws ReflectiveOperationException
	{
		Field f = declaring.getDeclaredField(field);
		f.setAccessible(true);
		f.set(o, value);
	}
}
