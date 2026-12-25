import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;

/**
 * Compares parity output between platforms: `java parity/Compare.java ROOT [--ref NAME] [--out DIR]`.
 * ROOT holds one folder per platform with `<scene>.png` and `<scene>.json` (see ParityHarness).
 * The reference platform (default `linux`) is the baseline for every other folder.
 */
public final class Compare {
    /** Semantics bounds may differ by this many pixels. */
    static final double BOUNDS_TOLERANCE_PX = 1.0;
    /** CIE76 colour distance below which two pixels look the same (a just-noticeable difference is about 2.3; anti-aliasing noise stays under 5). */
    static final double PIXEL_DELTA_E = 5.0;
    /** A scene passes when no more than this share of its pixels still differs after a 1 px neighbourhood match. */
    static final double SCENE_STRUCTURAL_LIMIT = 0.005;
    /** A text node whose crop differs structurally by more than this share has a glyph-shape difference. */
    static final double GLYPH_STRUCTURAL_LIMIT = 0.02;
    static final int SIDE_BY_SIDE_SCALE_DIVISOR = 2;

    record Node(String key, String text, double l, double t, double r, double b) {}

    record SceneResult(String platform, String scene, boolean imagesComparable, int nodesRef, int nodesMissing, int nodesExtra,
                       int nodesOver, double maxBoundsDelta, String worstNode, double pixelDiff, double structural,
                       int textNodes, int glyphMismatches, String worstGlyph) {
        boolean boundsPass() { return nodesMissing == 0 && nodesExtra == 0 && nodesOver == 0; }
        boolean imagePass() { return imagesComparable && structural <= SCENE_STRUCTURAL_LIMIT; }
    }

    public static void main(String[] args) throws IOException {
        Path root = null;
        String ref = "linux";
        Path out = null;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--ref" -> ref = args[++i];
                case "--out" -> out = Path.of(args[++i]);
                default -> root = Path.of(args[i]);
            }
        }
        if (root == null) throw new IllegalArgumentException("usage: Compare ROOT [--ref NAME] [--out DIR]");
        if (out == null) out = root.resolve("report");
        Files.createDirectories(out.resolve("diff"));
        Files.createDirectories(out.resolve("side-by-side"));
        System.setProperty("java.awt.headless", "true");

        List<String> platforms = new ArrayList<>();
        try (var dirs = Files.list(root)) {
            dirs.filter(Files::isDirectory).map(p -> p.getFileName().toString()).filter(n -> !n.equals("report") && !n.endsWith("-data")).sorted().forEach(platforms::add);
        }
        if (!platforms.contains(ref)) throw new IllegalStateException("reference platform '" + ref + "' not found in " + root + ": " + platforms);
        Path refDir = root.resolve(ref);
        List<String> scenes = new ArrayList<>();
        try (var files = Files.list(refDir)) {
            files.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".png")).map(n -> n.substring(0, n.length() - 4)).sorted().forEach(scenes::add);
        }

        List<SceneResult> results = new ArrayList<>();
        for (String scene : scenes) {
            List<String> shown = new ArrayList<>();
            List<BufferedImage> images = new ArrayList<>();
            BufferedImage refImage = ImageIO.read(refDir.resolve(scene + ".png").toFile());
            shown.add(ref);
            images.add(refImage);
            for (String platform : platforms) {
                if (platform.equals(ref)) continue;
                Path png = root.resolve(platform).resolve(scene + ".png");
                if (!Files.exists(png)) continue;
                BufferedImage image = ImageIO.read(png.toFile());
                SceneResult result = compare(root, ref, platform, scene, refImage, image, out);
                results.add(result);
                shown.add(platform);
                images.add(image);
            }
            sideBySide(scene, shown, images, out.resolve("side-by-side").resolve(scene + ".png"));
        }
        writeReport(ref, platforms, scenes, results, out);
        long failing = results.stream().filter(r -> !r.boundsPass() || !r.imagePass() || r.glyphMismatches() > 0).count();
        System.out.println(results.size() + " comparisons, " + failing + " differ. Report: " + out.resolve("report.md"));
    }

    static SceneResult compare(Path root, String ref, String platform, String scene, BufferedImage a, BufferedImage b, Path out) throws IOException {
        Map<String, Node> refNodes = nodes(root.resolve(ref).resolve(scene + ".json"));
        Map<String, Node> otherNodes = nodes(root.resolve(platform).resolve(scene + ".json"));
        int missing = 0, extra = 0, over = 0;
        double maxDelta = 0;
        String worst = "";
        for (var e : refNodes.entrySet()) {
            Node other = otherNodes.get(e.getKey());
            if (other == null) { missing++; continue; }
            Node n = e.getValue();
            double d = Math.max(Math.max(Math.abs(n.l - other.l), Math.abs(n.t - other.t)), Math.max(Math.abs(n.r - other.r), Math.abs(n.b - other.b)));
            if (d > BOUNDS_TOLERANCE_PX) over++;
            if (d > maxDelta) { maxDelta = d; worst = e.getKey(); }
        }
        for (String key : otherNodes.keySet()) if (!refNodes.containsKey(key)) extra++;

        boolean comparable = a.getWidth() == b.getWidth() && a.getHeight() == b.getHeight();
        double pixelDiff = 1, structural = 1;
        int textNodes = 0, glyphBad = 0;
        String worstGlyph = "";
        if (comparable) {
            boolean[] diff = new boolean[a.getWidth() * a.getHeight()];
            boolean[] structuralMask = new boolean[diff.length];
            int differing = markDifferences(a, b, diff, structuralMask);
            int structuralCount = 0;
            for (boolean s : structuralMask) if (s) structuralCount++;
            pixelDiff = differing / (double) diff.length;
            structural = structuralCount / (double) diff.length;
            writeDiff(a, structuralMask, out.resolve("diff").resolve(platform + "-" + scene + ".png"));
            double worstShare = 0;
            for (var e : refNodes.entrySet()) {
                Node n = e.getValue();
                if (n.text == null || n.text.isBlank() || !otherNodes.containsKey(e.getKey())) continue;
                textNodes++;
                int x0 = Math.max(0, (int) Math.floor(n.l) - 1), y0 = Math.max(0, (int) Math.floor(n.t) - 1);
                int x1 = Math.min(a.getWidth(), (int) Math.ceil(n.r) + 1), y1 = Math.min(a.getHeight(), (int) Math.ceil(n.b) + 1);
                int area = Math.max(1, (x1 - x0) * (y1 - y0)), bad = 0;
                for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) if (structuralMask[y * a.getWidth() + x]) bad++;
                double share = bad / (double) area;
                if (share > GLYPH_STRUCTURAL_LIMIT) {
                    glyphBad++;
                    if (share > worstShare) { worstShare = share; worstGlyph = "\"" + abbreviate(n.text) + "\" " + pct(share); }
                }
            }
        }
        return new SceneResult(platform, scene, comparable, refNodes.size(), missing, extra, over, maxDelta, worst, pixelDiff, structural, textNodes, glyphBad, worstGlyph);
    }

    /** Fills [diff] with pixels whose colour distance exceeds the threshold and [structural] with those that still differ after matching any pixel within 1 px. */
    static int markDifferences(BufferedImage a, BufferedImage b, boolean[] diff, boolean[] structural) {
        int w = a.getWidth(), h = a.getHeight();
        double[][] la = lab(a), lb = lab(b);
        int count = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x;
            if (delta(la, i, lb, i) <= PIXEL_DELTA_E) continue;
            diff[i] = true;
            count++;
            structural[i] = !(matchesNearby(la, lb, w, h, x, y) || matchesNearby(lb, la, w, h, x, y));
        }
        return count;
    }

    static boolean matchesNearby(double[][] from, double[][] to, int w, int h, int x, int y) {
        for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
            int nx = x + dx, ny = y + dy;
            if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
            if (delta(from, y * w + x, to, ny * w + nx) <= PIXEL_DELTA_E) return true;
        }
        return false;
    }

    static double delta(double[][] p, int i, double[][] q, int j) {
        double dl = p[0][i] - q[0][j], da = p[1][i] - q[1][j], db = p[2][i] - q[2][j];
        return Math.sqrt(dl * dl + da * da + db * db);
    }

    static double[][] lab(BufferedImage image) {
        int w = image.getWidth(), h = image.getHeight();
        int[] argb = image.getRGB(0, 0, w, h, null, 0, w);
        double[][] out = new double[3][argb.length];
        double[] lut = new double[256];
        for (int i = 0; i < 256; i++) { double c = i / 255.0; lut[i] = c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4); }
        for (int i = 0; i < argb.length; i++) {
            double r = lut[(argb[i] >> 16) & 0xFF], g = lut[(argb[i] >> 8) & 0xFF], bl = lut[argb[i] & 0xFF];
            double x = (0.4124564 * r + 0.3575761 * g + 0.1804375 * bl) / 0.95047;
            double y = 0.2126729 * r + 0.7151522 * g + 0.0721750 * bl;
            double z = (0.0193339 * r + 0.1191920 * g + 0.9503041 * bl) / 1.08883;
            double fx = f(x), fy = f(y), fz = f(z);
            out[0][i] = 116 * fy - 16;
            out[1][i] = 500 * (fx - fy);
            out[2][i] = 200 * (fy - fz);
        }
        return out;
    }

    static double f(double t) { return t > 0.008856 ? Math.cbrt(t) : 7.787 * t + 16.0 / 116; }

    static final Pattern NODE = Pattern.compile("\\{\"tag\":(null|\"(?:[^\"\\\\]|\\\\.)*\"),\"text\":(null|\"(?:[^\"\\\\]|\\\\.)*\"),\"desc\":(null|\"(?:[^\"\\\\]|\\\\.)*\"),\"role\":(null|\"(?:[^\"\\\\]|\\\\.)*\"),\"l\":([-0-9.eE]+),\"t\":([-0-9.eE]+),\"r\":([-0-9.eE]+),\"b\":([-0-9.eE]+)\\}");

    /** Nodes keyed by tag, else text, else role and description, each suffixed with its occurrence number in tree order. */
    static Map<String, Node> nodes(Path json) throws IOException {
        Map<String, Node> result = new TreeMap<>();
        Map<String, Integer> seen = new HashMap<>();
        Matcher m = NODE.matcher(Files.readString(json, StandardCharsets.UTF_8));
        while (m.find()) {
            String tag = unquote(m.group(1)), text = unquote(m.group(2)), desc = unquote(m.group(3)), role = unquote(m.group(4));
            String base = tag != null ? "tag:" + tag : text != null ? "text:" + text : "role:" + role + "/" + desc;
            int n = seen.merge(base, 1, Integer::sum);
            result.put(base + "#" + n, new Node(base, text, Double.parseDouble(m.group(5)), Double.parseDouble(m.group(6)), Double.parseDouble(m.group(7)), Double.parseDouble(m.group(8))));
        }
        if (result.isEmpty()) throw new IOException("no semantics nodes in " + json);
        return result;
    }

    static String unquote(String s) {
        if (s.equals("null")) return null;
        String body = s.substring(1, s.length() - 1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (c != '\\') { sb.append(c); continue; }
            char e = body.charAt(++i);
            switch (e) {
                case 'n' -> sb.append('\n');
                case 'u' -> { sb.append((char) Integer.parseInt(body.substring(i + 1, i + 5), 16)); i += 4; }
                default -> sb.append(e);
            }
        }
        return sb.toString();
    }

    static void writeDiff(BufferedImage base, boolean[] structural, Path file) throws IOException {
        int w = base.getWidth(), h = base.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int p = base.getRGB(x, y);
            int gray = (int) (0.3 * ((p >> 16) & 0xFF) + 0.59 * ((p >> 8) & 0xFF) + 0.11 * (p & 0xFF));
            int faded = 255 - (255 - gray) / 4;
            out.setRGB(x, y, structural[y * w + x] ? 0xFFFF0000 : 0xFF000000 | faded << 16 | faded << 8 | faded);
        }
        ImageIO.write(out, "png", file.toFile());
    }

    static void sideBySide(String scene, List<String> names, List<BufferedImage> images, Path file) throws IOException {
        int scale = SIDE_BY_SIDE_SCALE_DIVISOR, gap = 8, label = 22;
        int w = 0, h = 0;
        for (BufferedImage image : images) { w += image.getWidth() / scale + gap; h = Math.max(h, image.getHeight() / scale); }
        BufferedImage out = new BufferedImage(w, h + label, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, w, h + label);
        int x = 0;
        for (int i = 0; i < images.size(); i++) {
            BufferedImage image = images.get(i);
            g.setColor(Color.BLACK);
            g.drawString(names.get(i), x + 4, 15);
            g.drawImage(image, x, label, image.getWidth() / scale, image.getHeight() / scale, null);
            x += image.getWidth() / scale + gap;
        }
        g.dispose();
        ImageIO.write(out, "png", file.toFile());
    }

    static String pct(double share) { return String.format(Locale.ROOT, "%.2f%%", share * 100); }

    static String abbreviate(String s) { String one = s.replace('\n', ' '); return one.length() > 32 ? one.substring(0, 31) + "…" : one; }

    static void writeReport(String ref, List<String> platforms, List<String> scenes, List<SceneResult> results, Path out) throws IOException {
        StringBuilder md = new StringBuilder();
        md.append("# Parity report (reference: ").append(ref).append(")\n\n");
        md.append("Bounds tolerance ").append(BOUNDS_TOLERANCE_PX).append(" px. A pixel differs at CIE76 ΔE > ").append(PIXEL_DELTA_E)
            .append(" and counts as structural when no pixel within 1 px of the other image matches it. A scene passes at ≤ ")
            .append(pct(SCENE_STRUCTURAL_LIMIT)).append(" structural pixels. A text node has a glyph-shape difference above ")
            .append(pct(GLYPH_STRUCTURAL_LIMIT)).append(" structural pixels in its bounds.\n\n");
        md.append("## Per platform\n\n| Platform | Scenes | Bounds pass | Max bounds Δ (px) | Image pass | Mean structural | Max structural | Glyph-shape nodes |\n|---|---|---|---|---|---|---|---|\n");
        for (String p : platforms) {
            if (p.equals(ref)) continue;
            List<SceneResult> rs = results.stream().filter(r -> r.platform().equals(p)).toList();
            if (rs.isEmpty()) continue;
            long bounds = rs.stream().filter(SceneResult::boundsPass).count(), image = rs.stream().filter(SceneResult::imagePass).count();
            double maxDelta = rs.stream().mapToDouble(SceneResult::maxBoundsDelta).max().orElse(0);
            double mean = rs.stream().mapToDouble(SceneResult::structural).average().orElse(0), max = rs.stream().mapToDouble(SceneResult::structural).max().orElse(0);
            int glyphs = rs.stream().mapToInt(SceneResult::glyphMismatches).sum();
            md.append(String.format(Locale.ROOT, "| %s | %d | %d/%d | %.2f | %d/%d | %s | %s | %d |\n", p, rs.size(), bounds, rs.size(), maxDelta, image, rs.size(), pct(mean), pct(max), glyphs));
        }
        md.append("\n## Per scene\n\n| Platform | Scene | Ref nodes | Missing | Extra | Over 1 px | Max Δ px (worst node) | Pixels differing | Structural | Glyph-shape (worst) |\n|---|---|---|---|---|---|---|---|---|---|\n");
        for (SceneResult r : results) {
            md.append(String.format(Locale.ROOT, "| %s | %s | %d | %d | %d | %d | %.2f (%s) | %s | %s | %d/%d %s |\n", r.platform(), r.scene(), r.nodesRef(), r.nodesMissing(), r.nodesExtra(), r.nodesOver(),
                r.maxBoundsDelta(), r.worstNode().replace("|", "\\|"), r.imagesComparable() ? pct(r.pixelDiff()) : "size differs", r.imagesComparable() ? pct(r.structural()) : "n/a",
                r.glyphMismatches(), r.textNodes(), r.worstGlyph().replace("|", "\\|")));
        }
        Files.writeString(out.resolve("report.md"), md.toString(), StandardCharsets.UTF_8);
    }
}
