import net.veloclient.velo.client.cosmetics.capeart.CapeArt;
import net.veloclient.velo.client.cosmetics.capeart.CapeArt.*;
import java.util.*;
import java.util.zip.CRC32;

/** Prints what Java's CapeArt does with the made-up pictures of velo-app's cape_art tests (same formulas).
 *  java -cp <launcher.jar> CapeArtGate.java > velo-app/src/screens/locker/cape_art_java.txt */
public class CapeArtGate {
	static Picture input(int kind) {
		int[][] sizes = {{64, 32}, {128, 128}, {46, 22}, {22, 17}, {200, 100}, {300, 260}, {16, 16}, {640, 320}, {96, 96}};
		int w = sizes[kind][0], h = sizes[kind][1];
		int[] px = new int[w * h];
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int n = (x * 73856093) ^ (y * 19349663) ^ (kind * 83492791);
				int color = 0xFF000000 | (n >>> 3 & 0xFFFFFF);
				int c = color;
				if (kind == 0 || kind == 7) {
					double u = w / 64.0;
					int tx = (int) (x / u), ty = (int) (y / u);
					c = tx < 46 && ty < 22 && !(tx < 22 && ty >= 17) ? color : 0;
				} else if (kind == 1) {
					c = x < 92 && y < 44 && !(x < 44 && y >= 34) ? color : 0xFF102030;
				} else if (kind == 5 || kind == 8) {
					long dx = x - w / 2, dy = y - h / 2;
					c = dx * dx + dy * dy < (long) (h / 4) * (h / 4) ? color : 0xFFF0F0F0;
				} else if (kind == 6) {
					c = x > 3 && x < 12 && y > 2 && y < 13 ? color & 0x80FFFFFF : 0;
				}
				px[y * w + x] = c;
			}
		}
		return new Picture(px, w, h);
	}

	static String crc(Picture p) {
		CRC32 crc = new CRC32();
		for (int v : p.argb()) {
			crc.update(v >>> 24);
			crc.update(v >>> 16);
			crc.update(v >>> 8);
			crc.update(v);
		}
		return String.format("%08x", crc.getValue());
	}

	public static void main(String[] args) {
		for (int kind = 0; kind < 9; kind++) {
			Picture p = input(kind);
			Detection d = CapeArt.detect(p);
			System.out.println(kind + " input " + crc(p));
			System.out.println(kind + " " + d.kind() + " " + d.title() + " | " + d.detail() + " | " + d.pixelArt());
			Options def = Options.defaults(d, p);
			System.out.println(kind + " defaults " + def.fit().ordinal() + " " + def.scale() + " bg " + String.format("%08x", CapeArt.autoBackground(p)));
			Picture n = CapeArt.normalize(p, d);
			System.out.println(kind + " normalize " + n.width() + "x" + n.height() + " " + crc(n));
			Options[] all = {def.withScale(4),
					new Options(Fit.FILL, 1.7, 0.4, -0.6, def.background(), 2, false, def.elytra(), true),
					new Options(Fit.FIT, 1.0, -0.3, 0.8, 0xFF224466, 3, false, def.elytra(), def.artInside()),
					new Options(Fit.STRETCH, 2.0, def.panX(), def.panY(), def.background(), 1, def.pixelArt(), false, def.artInside())};
			for (int i = 0; i < all.length; i++) {
				Picture c = CapeArt.convert(p, all[i]);
				System.out.println(kind + " convert" + i + " " + c.width() + "x" + c.height() + " " + crc(c));
			}
		}
		List<Integer> out = new ArrayList<>();
		int[] picked = CapeArt.pickFrames(7, List.of(10, 50, 30, 100, 5, 5, 70), 3, out);
		System.out.println("pick " + Arrays.toString(picked) + " " + out);
		System.out.println("max " + CapeArt.maxFrames(64) + " " + CapeArt.maxFrames(1024) + " " + CapeArt.maxFrames(512));
	}
}
