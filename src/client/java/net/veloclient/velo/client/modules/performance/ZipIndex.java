package net.veloclient.velo.client.modules.performance;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The file names of an opened resource pack zip, sorted once, so "everything under this folder" is a lookup. Minecraft
 * walks every entry of every pack for each such question - dozens of times per reload, much of it on the main thread,
 * which with many or large packs freezes the game for seconds. ZipPackIndexMixin hands vanilla's own loop only the
 * entries of the folder, in the zip's order, so its checks and warnings stay as they are.
 *
 * <p>Kept per ZipFile object (a replaced or re-downloaded pack is opened as a new one) and dropped with it.
 * {@code -Dvelo.noZipIndex} turns it off.
 */
public final class ZipIndex {

	public static final boolean ON = !Boolean.getBoolean("velo.noZipIndex");

	private static final Map<ZipFile, ZipIndex> INDEXES = new WeakHashMap<>();

	private final String[] names;
	/** Where each name sits in the zip. */
	private final int[] places;

	private ZipIndex(ZipFile zip) {
		List<String> files = new ArrayList<>(zip.size());
		for (Enumeration<? extends ZipEntry> all = zip.entries(); all.hasMoreElements(); ) {
			ZipEntry entry = all.nextElement();
			if (!entry.isDirectory()) {
				files.add(entry.getName());
			}
		}
		Integer[] order = new Integer[files.size()];
		Arrays.setAll(order, i -> i);
		Arrays.sort(order, (a, b) -> files.get(a).compareTo(files.get(b)));
		names = new String[order.length];
		places = new int[order.length];
		for (int i = 0; i < order.length; i++) {
			names[i] = files.get(order[i]);
			places[i] = order[i];
		}
	}

	/** The zip's files whose name starts with {@code folder}, in zip order. */
	public static Enumeration<? extends ZipEntry> under(ZipFile zip, String folder) {
		if (!ON) {
			return zip.entries();
		}
		ZipIndex index;
		synchronized (INDEXES) {
			index = INDEXES.computeIfAbsent(zip, ZipIndex::new);
		}
		int from = Arrays.binarySearch(index.names, folder);
		from = from < 0 ? -from - 1 : from;
		int to = from;
		while (to < index.names.length && index.names[to].startsWith(folder)) {
			to++;
		}
		long[] found = new long[to - from];
		for (int i = 0; i < found.length; i++) {
			found[i] = (long) index.places[from + i] << 32 | (from + i);
		}
		Arrays.sort(found);
		List<ZipEntry> entries = new ArrayList<>(found.length);
		for (long place : found) {
			entries.add(zip.getEntry(index.names[(int) place]));
		}
		return Collections.enumeration(entries);
	}
}
