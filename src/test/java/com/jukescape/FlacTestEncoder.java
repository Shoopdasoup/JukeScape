package com.jukescape;

import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Random;

/**
 * A small FLAC encoder for testing the decoder: written from the specification (RFC 9639) to produce every kind of
 * frame and subframe the decoder has to read, rather than to compress well. Each frame cycles through the subframe
 * types, Rice parameter sizes, partition orders and escapes.
 */
final class FlacTestEncoder
{
	enum Stereo
	{
		INDEPENDENT, LEFT_SIDE, RIGHT_SIDE, MID_SIDE
	}

	int sampleRate = 44100;
	int bits = 16;
	int blockSize = 4096;
	Stereo stereo = Stereo.INDEPENDENT;
	/**
	 * Leave the sample rate and bit depth out of frame headers, so the decoder takes them from STREAMINFO.
	 */
	boolean sizesFromStreamInfo;
	boolean id3Tag;
	boolean padding;

	/**
	 * Per channel. Every sample must fit in {@link #bits} signed bits.
	 */
	long[][] samples;

	private static final int[] CRC8 = new int[256];
	private static final int[] CRC16 = new int[256];

	static
	{
		for (int i = 0; i < 256; i++)
		{
			int c8 = i;
			int c16 = i << 8;
			for (int b = 0; b < 8; b++)
			{
				c8 = (c8 & 0x80) != 0 ? (c8 << 1 ^ 0x07) & 0xFF : c8 << 1 & 0xFF;
				c16 = (c16 & 0x8000) != 0 ? (c16 << 1 ^ 0x8005) & 0xFFFF : c16 << 1 & 0xFFFF;
			}
			CRC8[i] = c8;
			CRC16[i] = c16;
		}
	}

	/**
	 * Makes two blocks hold one value throughout (for constant subframes), if the signal is long enough.
	 */
	void flatten(long value)
	{
		for (long[] channel : samples)
		{
			for (int i = blockSize; i < Math.min(channel.length, 3 * blockSize); i++)
			{
				channel[i] = value;
			}
		}
	}

	/**
	 * A test signal: tones plus noise, the second channel close to the first like real stereo.
	 */
	static long[][] signal(int channels, int bits, int length, long seed)
	{
		Random random = new Random(seed);
		long max = (1L << (bits - 1)) - 1;
		double amplitude = max * 0.7;
		long[][] out = new long[channels][length];
		for (int i = 0; i < length; i++)
		{
			double base = Math.sin(i * 0.031) * 0.6 + Math.sin(i * 0.17 + 1) * 0.25;
			for (int ch = 0; ch < channels; ch++)
			{
				double v = (base * (1 - 0.1 * ch) + random.nextGaussian() * 0.04) * amplitude;
				out[ch][i] = Math.max(-max - 1, Math.min(max, Math.round(v)));
			}
		}
		return out;
	}

	int channels()
	{
		return samples.length;
	}

	int length()
	{
		return samples[0].length;
	}

	byte[] md5()
	{
		try
		{
			MessageDigest md5 = MessageDigest.getInstance("MD5");
			int bytes = (bits + 7) / 8;
			for (int i = 0; i < length(); i++)
			{
				for (long[] channel : samples)
				{
					for (int b = 0; b < bytes; b++)
					{
						md5.update((byte) (channel[i] >> (8 * b)));
					}
				}
			}
			return md5.digest();
		}
		catch (NoSuchAlgorithmException e)
		{
			throw new IllegalStateException(e);
		}
	}

	byte[] encode()
	{
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		if (id3Tag)
		{
			byte[] tag = "some tag data".getBytes();
			out.write('I');
			out.write('D');
			out.write('3');
			out.write(4);
			out.write(0);
			out.write(0);
			// Size as four 7-bit bytes
			out.write(0);
			out.write(0);
			out.write(0);
			out.write(tag.length);
			out.write(tag, 0, tag.length);
		}

		Bits header = new Bits();
		header.write(0x664C6143, 32); // "fLaC"
		header.write(padding ? 0 : 1, 1); // Last metadata block?
		header.write(0, 7); // STREAMINFO
		header.write(34, 24);
		header.write(blockSize, 16);
		header.write(blockSize, 16);
		header.write(0, 24);
		header.write(0, 24);
		header.write(sampleRate, 20);
		header.write(channels() - 1, 3);
		header.write(bits - 1, 5);
		header.write((long) length() >>> 32, 4);
		header.write(length() & 0xFFFFFFFFL, 32);
		for (byte b : md5())
		{
			header.write(b & 0xFF, 8);
		}
		if (padding)
		{
			header.write(1, 1);
			header.write(1, 7); // PADDING
			header.write(100, 24);
			for (int i = 0; i < 100; i++)
			{
				header.write(0, 8);
			}
		}
		byte[] start = header.bytes();
		out.write(start, 0, start.length);

		int frame = 0;
		for (int at = 0; at < length(); at += blockSize, frame++)
		{
			byte[] bytes = frame(frame, at, Math.min(blockSize, length() - at));
			out.write(bytes, 0, bytes.length);
		}
		return out.toByteArray();
	}

	private byte[] frame(int number, int at, int size)
	{
		Bits b = new Bits();
		b.write(0xFFF8, 16); // Sync, fixed block size

		int blockCode;
		if (size == 192)
		{
			blockCode = 1;
		}
		else if (size == 1152)
		{
			blockCode = 3;
		}
		else if (size == 4096)
		{
			blockCode = 12;
		}
		else
		{
			blockCode = size <= 256 ? 6 : 7;
		}
		int rateCode = sizesFromStreamInfo ? 0 : rateCode(sampleRate);
		int channelCode = channels() == 2 && stereo != Stereo.INDEPENDENT ? 7 + stereo.ordinal() : channels() - 1;
		int sizeCode = sizesFromStreamInfo ? 0 : sizeCode(bits);
		b.write(blockCode, 4);
		b.write(rateCode, 4);
		b.write(channelCode, 4);
		b.write(sizeCode, 3);
		b.write(0, 1);
		writeUtf8(b, number);
		if (blockCode == 6)
		{
			b.write(size - 1, 8);
		}
		else if (blockCode == 7)
		{
			b.write(size - 1, 16);
		}
		if (rateCode == 12)
		{
			b.write(sampleRate / 1000, 8);
		}
		else if (rateCode == 13)
		{
			b.write(sampleRate, 16);
		}
		else if (rateCode == 14)
		{
			b.write(sampleRate / 10, 16);
		}
		int crc = 0;
		for (byte x : b.bytes())
		{
			crc = CRC8[crc ^ x & 0xFF];
		}
		b.write(crc, 8);

		long[][] channels = new long[channels()][size];
		for (int ch = 0; ch < channels(); ch++)
		{
			System.arraycopy(samples[ch], at, channels[ch], 0, size);
		}
		boolean[] side = new boolean[channels()];
		if (channels() == 2 && stereo != Stereo.INDEPENDENT)
		{
			long[] left = channels[0];
			long[] right = channels[1];
			long[] s = new long[size];
			long[] mid = new long[size];
			for (int i = 0; i < size; i++)
			{
				s[i] = left[i] - right[i];
				mid[i] = left[i] + right[i] >> 1;
			}
			switch (stereo)
			{
				case LEFT_SIDE:
					channels[1] = s;
					side[1] = true;
					break;
				case RIGHT_SIDE:
					channels[0] = s;
					side[0] = true;
					break;
				default:
					channels[0] = mid;
					channels[1] = s;
					side[1] = true;
					break;
			}
		}
		for (int ch = 0; ch < channels.length; ch++)
		{
			subframe(b, channels[ch], bits + (side[ch] ? 1 : 0), number * 5 + ch * 3); // 5 and 3 cycle through every variation
		}

		b.align();
		int crc16 = 0;
		for (byte x : b.bytes())
		{
			crc16 = (crc16 << 8 ^ CRC16[crc16 >> 8 ^ x & 0xFF]) & 0xFFFF;
		}
		b.write(crc16, 16);
		return b.bytes();
	}

	/**
	 * Writes one channel's subframe. {@code variant} picks its type and coding, so a file uses them all.
	 */
	private void subframe(Bits b, long[] x, int subBits, int variant)
	{
		int size = x.length;
		boolean constant = true;
		long common = 0;
		for (long v : x)
		{
			constant &= v == x[0];
			common |= v;
		}
		int wasted = common == 0 ? 0 : Math.min(Long.numberOfTrailingZeros(common), subBits - 1);
		if (constant)
		{
			wasted = 0;
		}
		long[] s = x;
		if (wasted > 0)
		{
			s = new long[size];
			for (int i = 0; i < size; i++)
			{
				s[i] = x[i] >> wasted;
			}
			subBits -= wasted;
		}

		int kind = constant ? -1 : variant % 7;
		int order = kind >= 0 && kind <= 4 ? Math.min(kind, size) : kind == 5 ? Math.min(8, size) : 0;
		int type = kind < 0 ? 0 : kind == 6 ? 1 : kind <= 4 ? 8 + order : 31 + order;
		b.write(0, 1);
		b.write(type, 6);
		if (wasted > 0)
		{
			b.write(1, 1);
			b.unary(wasted - 1);
		}
		else
		{
			b.write(0, 1);
		}

		if (kind < 0)
		{
			b.signed(s[0], subBits);
			return;
		}
		if (kind == 6)
		{
			for (long v : s)
			{
				b.signed(v, subBits);
			}
			return;
		}

		for (int i = 0; i < order; i++)
		{
			b.signed(s[i], subBits);
		}
		long[] residual = new long[size];
		if (kind <= 4)
		{
			for (int i = order; i < size; i++)
			{
				long prediction;
				switch (order)
				{
					case 0:
						prediction = 0;
						break;
					case 1:
						prediction = s[i - 1];
						break;
					case 2:
						prediction = 2 * s[i - 1] - s[i - 2];
						break;
					case 3:
						prediction = 3 * s[i - 1] - 3 * s[i - 2] + s[i - 3];
						break;
					default:
						prediction = 4 * s[i - 1] - 6 * s[i - 2] + 4 * s[i - 3] - s[i - 4];
						break;
				}
				residual[i] = s[i] - prediction;
			}
		}
		else
		{
			int precision = 12;
			int shift = 9;
			long[] coefficients = {800, -300, 120, -60, 30, -15, 8, -4};
			b.write(precision - 1, 4);
			b.signed(shift, 5);
			for (int j = 0; j < order; j++)
			{
				b.signed(coefficients[j], precision);
			}
			for (int i = order; i < size; i++)
			{
				long sum = 0;
				for (int j = 0; j < order; j++)
				{
					sum += coefficients[j] * s[i - 1 - j];
				}
				residual[i] = s[i] - (sum >> shift);
			}
		}
		residual(b, residual, order, variant);
	}

	private static void residual(Bits b, long[] r, int order, int variant)
	{
		int size = r.length;
		int partitionOrder = variant % 4;
		while (partitionOrder > 0 && (size % (1 << partitionOrder) != 0 || (size >> partitionOrder) < order))
		{
			partitionOrder--;
		}
		// Find the largest parameter needed, to pick the 4- or 5-bit parameter method
		int perPartition = size >> partitionOrder;
		int[] params = new int[1 << partitionOrder];
		boolean wide = variant % 2 == 1;
		for (int p = 0; p < params.length; p++)
		{
			int from = p == 0 ? order : p * perPartition;
			int to = (p + 1) * perPartition;
			long total = 0;
			for (int i = from; i < to; i++)
			{
				total += folded(r[i]);
			}
			long mean = to > from ? total / (to - from) : 0;
			int k = 0;
			while (k < 30 && mean >> (k + 1) > 0)
			{
				k++;
			}
			params[p] = k;
			wide |= k > 14;
		}
		int paramBits = wide ? 5 : 4;
		int escape = (1 << paramBits) - 1;
		b.write(wide ? 1 : 0, 2);
		b.write(partitionOrder, 4);
		for (int p = 0; p < params.length; p++)
		{
			int from = p == 0 ? order : p * perPartition;
			int to = (p + 1) * perPartition;
			// Every third subframe sends its first partition raw, if it fits the escape's 5-bit size
			int raw = p == 0 && variant % 3 == 0 ? rawBits(r, from, to) : -1;
			if (raw >= 0 && raw <= 31)
			{
				b.write(escape, paramBits);
				b.write(raw, 5);
				for (int i = from; i < to; i++)
				{
					if (raw > 0)
					{
						b.signed(r[i], raw);
					}
				}
				continue;
			}
			int k = params[p];
			b.write(k, paramBits);
			for (int i = from; i < to; i++)
			{
				long u = folded(r[i]);
				b.unary(u >>> k);
				b.write(u & ((1L << k) - 1), k);
			}
		}
	}

	private static long folded(long v)
	{
		return v >= 0 ? v << 1 : (-v << 1) - 1;
	}

	/**
	 * The signed bits the samples need, 0 if all are zero.
	 */
	private static int rawBits(long[] r, int from, int to)
	{
		int needed = 0;
		for (int i = from; i < to; i++)
		{
			long v = r[i];
			if (v != 0)
			{
				needed = Math.max(needed, 65 - Long.numberOfLeadingZeros(v < 0 ? ~v : v));
			}
		}
		return needed;
	}

	private static int rateCode(int rate)
	{
		switch (rate)
		{
			case 88200:
				return 1;
			case 176400:
				return 2;
			case 192000:
				return 3;
			case 8000:
				return 4;
			case 16000:
				return 5;
			case 22050:
				return 6;
			case 24000:
				return 7;
			case 32000:
				return 8;
			case 44100:
				return 9;
			case 48000:
				return 10;
			case 96000:
				return 11;
			default:
				if (rate % 1000 == 0 && rate / 1000 <= 255)
				{
					return 12;
				}
				return rate <= 65535 ? 13 : 14;
		}
	}

	private static int sizeCode(int bits)
	{
		switch (bits)
		{
			case 8:
				return 1;
			case 12:
				return 2;
			case 16:
				return 4;
			case 20:
				return 5;
			case 24:
				return 6;
			case 32:
				return 7;
			default:
				return 0;
		}
	}

	private static void writeUtf8(Bits b, int value)
	{
		if (value < 0x80)
		{
			b.write(value, 8);
		}
		else if (value < 0x800)
		{
			b.write(0xC0 | value >> 6, 8);
			b.write(0x80 | value & 0x3F, 8);
		}
		else
		{
			b.write(0xE0 | value >> 12, 8);
			b.write(0x80 | value >> 6 & 0x3F, 8);
			b.write(0x80 | value & 0x3F, 8);
		}
	}

	/**
	 * Writes bits most significant first.
	 */
	private static final class Bits
	{
		private final ByteArrayOutputStream out = new ByteArrayOutputStream();
		private int current;
		private int count;

		void write(long value, int n)
		{
			for (int i = n - 1; i >= 0; i--)
			{
				current = current << 1 | (int) (value >>> i & 1);
				if (++count == 8)
				{
					out.write(current);
					current = 0;
					count = 0;
				}
			}
		}

		void signed(long value, int n)
		{
			write(n == 64 ? value : value & ((1L << n) - 1), n);
		}

		void unary(long zeros)
		{
			for (long i = 0; i < zeros; i++)
			{
				write(0, 1);
			}
			write(1, 1);
		}

		void align()
		{
			while (count != 0)
			{
				write(0, 1);
			}
		}

		byte[] bytes()
		{
			return out.toByteArray();
		}
	}
}
