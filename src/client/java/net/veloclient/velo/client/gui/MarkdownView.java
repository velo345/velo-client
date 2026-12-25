package net.veloclient.velo.client.gui;

import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.veloclient.velo.client.gui.title.MenuKit;
import net.veloclient.velo.client.gui.widget.VeloDraw;
import net.veloclient.velo.client.gui.widget.VeloUi;
import net.veloclient.velo.client.theme.ThemeManager;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A mod description as Modrinth writes them (Markdown with some HTML in it), laid out for a narrow column: headings,
 * paragraphs, lists, quotes, code, links and pictures. What it doesn't know it shows as plain text.
 */
public final class MarkdownView {

	private static final int LINE = 11;

	private record Span(String text, boolean bold, boolean code, String link) {
	}

	private enum Kind { TEXT, HEADING, ITEM, QUOTE, CODE, PICTURES, RULE }

	private record Pic(String url, String alt, String link, int hint) {
	}

	private static final class Block {
		final Kind kind;
		final List<Span> spans = new ArrayList<>();
		final List<Pic> pics = new ArrayList<>();
		int level;
		String bullet = "";

		Block(Kind kind) {
			this.kind = kind;
		}
	}

	/** One thing to draw at {@code y} from the top: a piece of text, a picture, a box or a rule. */
	private record Op(int x, int y, int w, int h, Text text, int color, String link, ModImages.Picture picture, int fill) {
	}

	private final List<Block> blocks;
	private final List<Op> ops = new ArrayList<>();
	private int laidWidth = -1;
	private int laidPictures = -1;
	private int height;

	public MarkdownView(String markdown) {
		this.blocks = parse(markdown == null ? "" : markdown);
	}

	public boolean empty() {
		return blocks.isEmpty();
	}

	// ---- Reading ----

	private static final Pattern IMG_TAG = Pattern.compile("(?is)<img\\b[^>]*>");
	private static final Pattern LINK_TAG = Pattern.compile("(?is)<a\\b[^>]*?href\\s*=\\s*[\"']([^\"']*)[\"'][^>]*>(.*?)</a>");
	private static final Pattern INLINE = Pattern.compile("\\[!\\[([^\\]]*)]\\(\\s*(\\S+?)(?:\\s+\"[^\"]*\")?\\s*\\)]\\(\\s*(\\S+?)\\s*\\)"
			+ "|!\\[([^\\]]*)]\\(\\s*(\\S+?)(?:\\s+\"[^\"]*\")?\\s*\\)"
			+ "|\\[([^\\]]*)]\\(\\s*(\\S+?)(?:\\s+\"[^\"]*\")?\\s*\\)"
			+ "|(\\*\\*|__)|`([^`]+)`|<?(https?://[^\\s<>)\\]]+)>?");

	private static String attribute(String tag, String name) {
		Matcher m = Pattern.compile("(?is)\\b" + name + "\\s*=\\s*[\"']([^\"']*)[\"']").matcher(tag);
		return m.find() ? m.group(1) : "";
	}

	private static String fromHtml(String s) {
		s = s.replaceAll("(?s)<!--.*?-->", "");
		s = IMG_TAG.matcher(s).replaceAll(m -> {
			String width = attribute(m.group(), "width").replaceAll("[^0-9%]", "");
			return Matcher.quoteReplacement("![" + (width.isEmpty() || width.endsWith("%") ? "" : "w=" + width) + "](" + attribute(m.group(), "src") + ")");
		});
		s = LINK_TAG.matcher(s).replaceAll(m -> Matcher.quoteReplacement("[" + m.group(2).replaceAll("\\s*\\n\\s*", " ").strip() + "](" + m.group(1) + ")"));
		s = s.replaceAll("(?i)<iframe\\b[^>]*?src\\s*=\\s*[\"']([^\"']*)[\"'][^>]*>(\\s*</iframe>)?", "\n[Watch the video]($1)\n");
		s = s.replaceAll("(?i)<h([1-6])\\b[^>]*>\\s*", "\n$1#HEAD ").replaceAll("(?i)</h[1-6]>", "\n");
		s = s.replaceAll("(?i)<li\\b[^>]*>\\s*", "\n- ").replaceAll("(?i)<(br|/p|p|/div|div|/center|center|/li|/ul|ul|/ol|ol|/tr|tr|hr|summary|/summary|details|/details)\\b[^>]*/?>", "\n");
		s = s.replaceAll("(?i)</?(b|strong)\\b[^>]*>", "**");
		s = s.replaceAll("</?[a-zA-Z][^>\\n]*>", "");
		return s.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&");
	}

	private static List<Block> parse(String markdown) {
		List<Block> out = new ArrayList<>();
		String source = markdown.length() > 40_000 ? markdown.substring(0, 40_000) : markdown;
		String[] lines = fromHtml(source.replace("\r", "")).split("\n");
		StringBuilder paragraph = new StringBuilder();
		boolean code = false;
		for (String raw : lines) {
			if (raw.strip().startsWith("```")) {
				flush(out, paragraph);
				code = !code;
				continue;
			}
			if (code) {
				Block block = new Block(Kind.CODE);
				block.spans.add(new Span(raw.replace("\t", "    "), false, true, null));
				out.add(block);
				continue;
			}
			String line = raw.strip();
			if (line.isEmpty()) {
				flush(out, paragraph);
				continue;
			}
			if (line.matches("^([-*_])\\1{2,}$")) {
				flush(out, paragraph);
				out.add(new Block(Kind.RULE));
				continue;
			}
			Matcher heading = Pattern.compile("^(#{1,6})\\s+(.*?)\\s*#*$").matcher(line);
			Matcher htmlHeading = Pattern.compile("^([1-6])#HEAD (.*)$").matcher(line);
			if (heading.matches() || htmlHeading.matches()) {
				flush(out, paragraph);
				boolean md = heading.matches();
				Block block = new Block(Kind.HEADING);
				block.level = md ? heading.group(1).length() : Integer.parseInt(htmlHeading.group(1));
				inline(block, md ? heading.group(2) : htmlHeading.group(2));
				add(out, block);
				continue;
			}
			Matcher item = Pattern.compile("^([-*+]|\\d+[.)])\\s+(.*)$").matcher(line);
			if (item.matches()) {
				flush(out, paragraph);
				Block block = new Block(Kind.ITEM);
				block.level = Math.min(3, (raw.length() - raw.stripLeading().length()) / 2);
				block.bullet = item.group(1).length() > 1 ? item.group(1) : "•";
				inline(block, item.group(2));
				add(out, block);
				continue;
			}
			if (line.startsWith(">")) {
				flush(out, paragraph);
				Block block = new Block(Kind.QUOTE);
				inline(block, line.replaceFirst("^>+\\s*(\\[![A-Z]+])?\\s*", ""));
				add(out, block);
				continue;
			}
			if (line.startsWith("|")) {
				flush(out, paragraph);
				if (!line.matches("^[|:\\-\\s]+$")) {
					Block block = new Block(Kind.TEXT);
					inline(block, String.join("   ", line.replaceAll("^\\||\\|$", "").split("\\|")).strip());
					add(out, block);
				}
				continue;
			}
			paragraph.append(paragraph.isEmpty() ? "" : " ").append(line);
		}
		flush(out, paragraph);
		return out;
	}

	private static void flush(List<Block> out, StringBuilder paragraph) {
		if (paragraph.isEmpty()) {
			return;
		}
		Block block = new Block(Kind.TEXT);
		inline(block, paragraph.toString());
		add(out, block);
		paragraph.setLength(0);
	}

	/** A block, with the pictures found in it as a row of their own after its words. */
	private static void add(List<Block> out, Block block) {
		if (block.spans.stream().anyMatch(s -> !s.text().isBlank())) {
			out.add(block);
		}
		if (!block.pics.isEmpty()) {
			Block pictures = new Block(Kind.PICTURES);
			pictures.pics.addAll(block.pics);
			out.add(pictures);
		}
	}

	private static void inline(Block block, String text) {
		Matcher m = INLINE.matcher(text);
		boolean bold = false;
		int from = 0;
		while (m.find()) {
			if (m.start() > from) {
				block.spans.add(new Span(plain(text.substring(from, m.start())), bold, false, null));
			}
			from = m.end();
			if (m.group(2) != null) {
				picture(block, m.group(2), m.group(1), m.group(3));
			} else if (m.group(5) != null) {
				picture(block, m.group(5), m.group(4), null);
			} else if (m.group(7) != null) {
				String label = plain(m.group(6).replace("**", ""));
				block.spans.add(new Span(label.isBlank() ? m.group(7) : label, bold, false, m.group(7)));
			} else if (m.group(8) != null) {
				bold = !bold;
			} else if (m.group(9) != null) {
				block.spans.add(new Span(m.group(9), bold, true, null));
			} else {
				block.spans.add(new Span(m.group(10), bold, false, m.group(10)));
			}
		}
		if (from < text.length()) {
			block.spans.add(new Span(plain(text.substring(from)), bold, false, null));
		}
	}

	private static String plain(String s) {
		return s.replaceAll("(?<![\\w\\\\])\\*(?=\\S)|(?<=\\S)\\*(?!\\w)", "").replace("~~", "").replaceAll("\\\\(?=\\p{Punct})", "");
	}

	private static void picture(Block block, String url, String alt, String link) {
		int hint = 0;
		if (alt != null && alt.startsWith("w=")) {
			try {
				hint = Integer.parseInt(alt.substring(2));
			} catch (NumberFormatException ignored) {
				// its own size then
			}
			alt = "";
		}
		if (ModImages.allowed(url)) {
			block.pics.add(new Pic(url, alt, link, hint));
		} else if (link != null) {
			// a badge from elsewhere: the link itself, in words
			String name = alt == null || alt.isBlank() ? link.replaceFirst("^https?://(www\\.)?", "").replaceFirst("/.*$", "") : alt;
			block.spans.add(new Span(name + "  ", false, false, link));
		}
	}

	// ---- Laying out ----

	private static Text styled(String s, Span span, boolean heading, int level) {
		if (heading) {
			return level <= 2 ? MenuKit.title13(s) : MenuKit.uiBold(s);
		}
		return span.code() ? MenuKit.mono(s) : span.bold() ? MenuKit.uiBold(s) : MenuKit.ui(s);
	}

	private void layout(TextRenderer textRenderer, int width) {
		ops.clear();
		laidWidth = width;
		laidPictures = ModImages.arrived();
		int y = 0;
		int linkColor = 0xFF7CB7FF;
		int text = ThemeManager.active().text();
		Kind before = null;
		for (Block block : blocks) {
			if (before != null && !(before == Kind.CODE && block.kind == Kind.CODE) && !(before == Kind.ITEM && block.kind == Kind.ITEM)) {
				y += block.kind == Kind.HEADING ? 8 : 5;
			}
			before = block.kind;
			if (block.kind == Kind.RULE) {
				ops.add(new Op(0, y + 2, width, 1, null, 0, null, null, 0x22FFFFFF));
				y += 5;
				continue;
			}
			if (block.kind == Kind.PICTURES) {
				y = pictures(textRenderer, block, width, y);
				continue;
			}
			int indent = block.kind == Kind.ITEM ? 12 + block.level * 10 : block.kind == Kind.QUOTE ? 10 : block.kind == Kind.CODE ? 6 : 0;
			int lineHeight = block.kind == Kind.HEADING && block.level <= 2 ? 15 : LINE;
			if (block.kind == Kind.ITEM) {
				Text bullet = MenuKit.ui(block.bullet);
				ops.add(new Op(Math.max(0, indent - MenuKit.width(textRenderer, bullet) - 4), y, 0, 0, bullet, VeloUi.muted(), null, null, 0));
			}
			int color = block.kind == Kind.HEADING ? text : block.kind == Kind.QUOTE ? VeloUi.muted() : VeloUi.withAlpha(text, 0xD8);
			int top = y;
			int x = indent;
			if (block.kind == Kind.CODE) {
				ops.add(new Op(0, y - 2, width, lineHeight, null, 0, null, null, 0x14FFFFFF));
			}
			for (Span span : block.spans) {
				// words keep their trailing space, so the next one starts where it should
				for (String word : span.text().split("(?<= )")) {
					if (word.isEmpty()) {
						continue;
					}
					Text piece = styled(word, span, block.kind == Kind.HEADING, block.level);
					int w = MenuKit.width(textRenderer, piece);
					int visible = MenuKit.width(textRenderer, styled(word.stripTrailing(), span, block.kind == Kind.HEADING, block.level));
					if (x > indent && x + visible > width) {
						x = indent;
						y += lineHeight;
					}
					if (visible > width - indent) {
						piece = MenuKit.fit(textRenderer, piece, width - indent);
						w = MenuKit.width(textRenderer, piece);
						visible = w;
					}
					ops.add(new Op(x, y, visible, lineHeight - 1, piece, span.link() != null ? linkColor : color, span.link(), null, 0));
					x += w;
				}
			}
			y += lineHeight;
			if (block.kind == Kind.QUOTE) {
				ops.add(new Op(0, top - 1, 2, y - top, null, 0, null, null, 0x55FFFFFF));
			}
		}
		height = y;
	}

	/** Pictures side by side while they fit (badges), else one per line; half a GUI pixel per picture pixel. */
	private int pictures(TextRenderer textRenderer, Block block, int width, int y) {
		int x = 0;
		int rowHeight = 0;
		for (Pic pic : block.pics) {
			ModImages.Picture picture = ModImages.url(pic.url(), 900);
			int w;
			int h;
			if (picture == null) {
				w = pic.hint() > 0 ? Math.min(width, pic.hint() / 2) : 90;
				h = 34;
			} else {
				w = Math.max(8, Math.min(width, (pic.hint() > 0 ? pic.hint() : picture.width()) / 2));
				h = Math.max(1, Math.round(w * picture.height() / (float) picture.width()));
				if (h > 220) {
					w = Math.max(1, w * 220 / h);
					h = 220;
				}
			}
			if (x > 0 && x + w > width) {
				x = 0;
				y += rowHeight + 4;
				rowHeight = 0;
			}
			ops.add(new Op(x, y, w, h, null, 0, pic.link(), picture, picture == null ? 0x10FFFFFF : 0));
			x += w + 4;
			rowHeight = Math.max(rowHeight, h);
		}
		return y + rowHeight;
	}

	// ---- Drawing ----

	/**
	 * Draws at (x, y) in a column {@code width} wide, only what lies between {@code clipTop} and {@code clipBottom}; adds
	 * a click spot for every visible link. Returns the whole height.
	 */
	public int draw(DrawContext context, TextRenderer textRenderer, int x, int y, int width, int clipTop, int clipBottom, int mouseX, int mouseY,
			List<VeloUi.Hit> hits, java.util.function.Consumer<String> open) {
		if (width != laidWidth || laidPictures != ModImages.arrived()) {
			layout(textRenderer, width);
		}
		boolean mouseIn = mouseY >= clipTop && mouseY < clipBottom;
		for (Op op : ops) {
			int top = y + op.y();
			if (top + Math.max(op.h(), LINE) < clipTop || top > clipBottom) {
				continue;
			}
			if (op.picture() != null) {
				ModImages.draw(context, op.picture(), x + op.x(), top, op.w(), op.h());
			} else if (op.text() == null) {
				VeloDraw.fillRounded(context, x + op.x(), top, op.w(), op.h(), op.h() > 2 && op.w() > 2 ? 3 : 0, op.fill());
			} else {
				MenuKit.text(context, textRenderer, op.text(), x + op.x(), top, op.color());
			}
			if (op.link() != null && mouseIn) {
				boolean hover = VeloUi.inside(mouseX, mouseY, x + op.x(), top, op.w(), op.h());
				if (hover && op.text() != null) {
					context.fill(x + op.x(), top + op.h() - 1, x + op.x() + op.w(), top + op.h(), op.color());
				}
				String link = op.link();
				hits.add(new VeloUi.Hit(x + op.x(), top, op.w(), op.h(), () -> open.accept(link)));
			}
		}
		return height;
	}
}
