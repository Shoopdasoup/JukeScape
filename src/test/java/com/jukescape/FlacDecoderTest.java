package com.jukescape;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.Assume;
import org.junit.Test;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * The FLAC decoder, against files from {@link FlacTestEncoder} that use every coding the format has, and optionally
 * against a folder of real files: {@code gradlew test -PflacDir=<folder>}.
 */
public class FlacDecoderTest
{
	private static FlacTestEncoder encoder(int channels, int bits, int rate, int blockSize, int length, long seed)
	{
		FlacTestEncoder e = new FlacTestEncoder();
		e.bits = bits;
		e.sampleRate = rate;
		e.blockSize = blockSize;
		e.samples = FlacTestEncoder.signal(channels, bits, length, seed);
		e.flatten(5);
		return e;
	}

	/**
	 * Decodes {@code e}'s file and checks every sample, the length, and the MD5 stored in it.
	 */
	private static void roundTrip(FlacTestEncoder e) throws IOException
	{
		byte[] file = e.encode();
		try (FlacDecoder d = new FlacDecoder(new ByteArrayInputStream(file)))
		{
			assertEquals(e.sampleRate, d.sampleRate);
			assertEquals(e.channels(), d.channels);
			assertEquals(e.bits, d.bitsPerSample);
			assertEquals(e.length(), d.totalSamples);
			assertArrayEquals(e.md5(), d.md5);
			int at = 0;
			while (d.readFrame())
			{
				for (int ch = 0; ch < e.channels(); ch++)
				{
					for (int i = 0; i < d.blockSize; i++)
					{
						if (e.samples[ch][at + i] != d.samples[ch][i])
						{
							fail("sample " + (at + i) + " of channel " + ch + " is " + d.samples[ch][i] + ", should be "
								+ e.samples[ch][at + i]);
						}
					}
				}
				at += d.blockSize;
			}
			assertEquals("every sample decoded", e.length(), at);
		}
	}

	@Test
	public void cdQualityInEveryStereoMode() throws IOException
	{
		for (FlacTestEncoder.Stereo mode : FlacTestEncoder.Stereo.values())
		{
			FlacTestEncoder e = encoder(2, 16, 44100, 4096, 30000, mode.ordinal());
			e.stereo = mode;
			roundTrip(e);
		}
	}

	@Test
	public void hiRes() throws IOException
	{
		FlacTestEncoder e = encoder(2, 24, 96000, 4096, 20000, 1);
		e.stereo = FlacTestEncoder.Stereo.MID_SIDE;
		roundTrip(e);
	}

	@Test
	public void thirtyTwoBitWithAThirtyThreeBitSideChannel() throws IOException
	{
		FlacTestEncoder e = encoder(2, 32, 48000, 1152, 10000, 2);
		e.stereo = FlacTestEncoder.Stereo.LEFT_SIDE;
		roundTrip(e);
	}

	@Test
	public void oddSizesAndRates() throws IOException
	{
		// 20-bit at a rate that's only in the frame header as a 16-bit number, odd block size
		FlacTestEncoder twenty = encoder(2, 20, 37800, 1000, 9000, 3);
		twenty.stereo = FlacTestEncoder.Stereo.RIGHT_SIDE;
		roundTrip(twenty);
		// 8-bit mono in 192-sample blocks
		roundTrip(encoder(1, 8, 22050, 192, 5000, 4));
		// 12-bit mono in tiny blocks: hundreds of frames, so frame numbers take two bytes
		roundTrip(encoder(1, 12, 8000, 64, 20000, 5));
		// A rate given in kHz, and a 24-bit depth only STREAMINFO states
		FlacTestEncoder fromInfo = encoder(2, 24, 11000, 4096, 9000, 6);
		roundTrip(fromInfo);
		fromInfo.sizesFromStreamInfo = true;
		roundTrip(fromInfo);
	}

	@Test
	public void wastedBits() throws IOException
	{
		FlacTestEncoder e = encoder(1, 16, 44100, 4096, 12000, 7);
		for (int i = 0; i < e.length(); i++)
		{
			e.samples[0][i] = e.samples[0][i] / 4 * 4; // The low 2 bits are always 0
		}
		roundTrip(e);
	}

	@Test
	public void tagsAndPaddingBeforeTheAudio() throws IOException
	{
		FlacTestEncoder e = encoder(2, 16, 48000, 4096, 9000, 8);
		e.id3Tag = true;
		e.padding = true;
		roundTrip(e);
	}

	@Test
	public void sixteenBitPlayback() throws IOException
	{
		Path dir = Files.createTempDirectory("flac");
		// 24-bit drops its low 8 bits; 8-bit is scaled up
		for (int bits : new int[]{24, 8, 16})
		{
			FlacTestEncoder e = encoder(2, bits, 44100, 4096, 9000, bits);
			Path file = Files.write(dir.resolve(bits + ".flac"), e.encode());
			try (PcmSource source = PcmSource.open(file))
			{
				assertEquals(16, source.format().getSampleSizeInBits());
				assertEquals(2, source.format().getChannels());
				assertEquals(44100f, source.format().getSampleRate(), 0);
				byte[] all = readAll(source);
				assertEquals(e.length() * 4, all.length);
				for (int i = 0; i < e.length(); i++)
				{
					for (int ch = 0; ch < 2; ch++)
					{
						long full = e.samples[ch][i];
						short expected = (short) (bits >= 16 ? full >> (bits - 16) : full << (16 - bits));
						int at = (i * 2 + ch) * 2;
						short got = (short) (all[at] & 0xFF | all[at + 1] << 8);
						if (expected != got)
						{
							fail(bits + "-bit sample " + i + " plays as " + got + ", should be " + expected);
						}
					}
				}
			}
		}
	}

	@Test
	public void damagedFramesAreSkipped() throws IOException
	{
		FlacTestEncoder e = encoder(2, 16, 44100, 1152, 100000, 9);
		byte[] file = e.encode();
		Random noise = new Random(7);
		for (int n = 0; n < 15; n++)
		{
			int at = file.length / 4 + noise.nextInt(file.length / 2);
			for (int j = 0; j < 48 && at + j < file.length; j++)
			{
				file[at + j] = (byte) noise.nextInt();
			}
		}
		long decoded = 0;
		try (FlacDecoder d = new FlacDecoder(new ByteArrayInputStream(file)))
		{
			while (d.readFrame())
			{
				decoded += d.blockSize;
			}
		}
		assertTrue("decoded " + decoded + " of " + e.length(), decoded > e.length() * 0.6 && decoded <= e.length());

		Path damaged = Files.write(Files.createTempDirectory("flac").resolve("damaged.flac"), file);
		try (PcmSource source = PcmSource.open(damaged))
		{
			assertTrue(readAll(source).length > 0);
		}
	}

	@Test
	public void filesThatCantPlayAreRefused() throws IOException
	{
		Path dir = Files.createTempDirectory("flac");
		refused(Files.write(dir.resolve("fake.flac"), "not a flac file at all".getBytes()));
		byte[] good = encoder(2, 16, 44100, 4096, 9000, 10).encode();
		refused(Files.write(dir.resolve("cut.flac"), Arrays.copyOf(good, 30)));
		refused(Files.write(dir.resolve("surround.flac"), encoder(3, 16, 44100, 4096, 9000, 11).encode()));
	}

	/**
	 * Every .flac file in the folder given by -PflacDir decodes to the MD5 stored in it.
	 */
	@Test
	public void realFiles() throws Exception
	{
		String dir = System.getProperty("jukescape.flacDir");
		Assume.assumeTrue("set -PflacDir=<folder> to check real files", dir != null);
		List<Path> files;
		try (Stream<Path> walk = Files.walk(Paths.get(dir)))
		{
			files = walk.filter(p -> p.toString().toLowerCase().endsWith(".flac")).sorted().collect(Collectors.toList());
		}
		assertFalse("no .flac files in " + dir, files.isEmpty());
		List<String> bad = new ArrayList<>();
		int checked = 0;
		for (Path p : files)
		{
			try (InputStream in = new BufferedInputStream(Files.newInputStream(p), 1 << 16); FlacDecoder d = new FlacDecoder(in))
			{
				MessageDigest md5 = MessageDigest.getInstance("MD5");
				int bytes = (d.bitsPerSample + 7) / 8;
				byte[] out = new byte[65536 * d.channels * bytes];
				while (d.readFrame())
				{
					int len = 0;
					for (int i = 0; i < d.blockSize; i++)
					{
						for (int ch = 0; ch < d.channels; ch++)
						{
							for (int b = 0; b < bytes; b++)
							{
								out[len++] = (byte) (d.samples[ch][i] >> (8 * b));
							}
						}
					}
					md5.update(out, 0, len);
				}
				boolean unset = Arrays.equals(d.md5, new byte[16]);
				if (!unset && !Arrays.equals(md5.digest(), d.md5))
				{
					bad.add(p.toString());
				}
				checked++;
			}
			catch (IOException e)
			{
				bad.add(p + ": " + e);
			}
		}
		System.out.println("checked " + checked + " FLAC files in " + dir);
		assertEquals("files that don't match their MD5", List.of(), bad);
	}

	private static void refused(Path file)
	{
		try (PcmSource ignored = PcmSource.open(file))
		{
			fail(file.getFileName() + " should be refused");
		}
		catch (IOException expected)
		{
			// Shown to the player
		}
	}

	private static byte[] readAll(PcmSource source) throws IOException
	{
		java.io.ByteArrayOutputStream all = new java.io.ByteArrayOutputStream();
		byte[] buf = new byte[4096];
		int n;
		while ((n = source.read(buf)) > 0)
		{
			all.write(buf, 0, n);
		}
		return all.toByteArray();
	}
}
