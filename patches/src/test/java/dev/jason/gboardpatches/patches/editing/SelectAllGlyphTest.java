package dev.jason.gboardpatches.patches.editing;

import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.*;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Visual contract of the Select All toolbar glyph: a dashed square outline with an inner
 * selection ring, not a letter inside a solid frame. Rasterises the vector with a non-zero
 * winding test; the path uses only M/H/V/Z so no Android runtime is needed.
 */
public class SelectAllGlyphTest {
    private static final String RES =
            "patches/src/main/resources/editing-access-points-res/drawable/gboard_patches_select_all.xml";

    private static Path root() {
        Path root = Path.of("").toAbsolutePath();
        while (root != null && !Files.exists(root.resolve("settings.gradle.kts"))) root = root.getParent();
        assertNotNull(root);
        return root;
    }

    private static List<double[][]> contours() throws Exception {
        String xml = Files.readString(root().resolve(RES));
        assertTrue(xml.contains("android:viewportWidth=\"960\"") && xml.contains("android:viewportHeight=\"960\""));
        assertTrue("one tintable fill", xml.contains("#FFFFFFFF") && !xml.contains("<group"));
        Matcher data = Pattern.compile("android:pathData=\"([^\"]+)\"").matcher(xml);
        assertTrue(data.find());
        String path = data.group(1);
        assertTrue("only M/H/V/Z commands", path.matches("[MHVZ0-9.,\\-]+"));
        List<double[][]> out = new ArrayList<>();
        List<double[]> current = new ArrayList<>();
        double x = 0, y = 0;
        Matcher token = Pattern.compile("([MHVZ])([0-9.\\-]*)(?:,([0-9.\\-]+))?").matcher(path);
        while (token.find()) {
            switch (token.group(1)) {
                case "M": x = Double.parseDouble(token.group(2)); y = Double.parseDouble(token.group(3)); current.add(new double[]{x, y}); break;
                case "H": x = Double.parseDouble(token.group(2)); current.add(new double[]{x, y}); break;
                case "V": y = Double.parseDouble(token.group(2)); current.add(new double[]{x, y}); break;
                default: out.add(current.toArray(new double[0][])); current = new ArrayList<>();
            }
        }
        assertTrue(current.isEmpty());
        return out;
    }

    private static boolean filled(List<double[][]> contours, double px, double py) {
        int winding = 0;
        for (double[][] c : contours) {
            for (int i = 0; i < c.length; i++) {
                double[] a = c[i], b = c[(i + 1) % c.length];
                if (a[1] <= py) { if (b[1] > py && cross(a, b, px, py) > 0) winding++; }
                else if (b[1] <= py && cross(a, b, px, py) < 0) winding--;
            }
        }
        return winding != 0;
    }

    private static double cross(double[] a, double[] b, double px, double py) {
        return (b[0] - a[0]) * (py - a[1]) - (px - a[0]) * (b[1] - a[1]);
    }

    @Test public void outlineIsDashedOnEverySideAndKeepsCorners() throws Exception {
        List<double[][]> g = contours();
        for (double[] corner : new double[][]{{160, 160}, {800, 160}, {160, 800}, {800, 800}}) {
            assertTrue("corner dash", filled(g, corner[0], corner[1]));
        }
        for (double[] gap : new double[][]{{240, 160}, {720, 160}, {240, 800}, {160, 240}, {800, 240}, {160, 720}}) {
            assertFalse("gap between dashes at " + gap[0] + "," + gap[1], filled(g, gap[0], gap[1]));
        }
        for (double[] dash : new double[][]{{480, 160}, {480, 800}, {160, 480}, {800, 480}}) {
            assertTrue("mid dash at " + dash[0] + "," + dash[1], filled(g, dash[0], dash[1]));
        }
    }

    @Test public void innerSelectionIsARingAndNoLetterShapeRemains() throws Exception {
        List<double[][]> g = contours();
        assertTrue("ring stroke", filled(g, 360, 480) && filled(g, 480, 360) && filled(g, 600, 480));
        assertFalse("ring hole", filled(g, 480, 480));
        assertFalse("space between outline and ring", filled(g, 260, 480));
        // The previous glyph drew an "A" with diagonals crossing the centre of the frame.
        assertFalse(filled(g, 440, 440) || filled(g, 520, 520));
        assertFalse("solid frame edge midpoints must be dashed, not continuous", filled(g, 240, 160));
    }

    @Test public void tokenAndResourceNameAreUnchanged() throws Exception {
        assertTrue(Files.exists(root().resolve(RES)));
        String contribution = Files.readString(root().resolve(
                "extensions/extension/src/main/java/dev/jason/gboardpatches/extension/editingaccesspoints/EditorAction.java"));
        assertTrue(contribution.contains("SELECT_ALL(\"text_edit_select_all\", android.R.id.selectAll)"));
    }
}
