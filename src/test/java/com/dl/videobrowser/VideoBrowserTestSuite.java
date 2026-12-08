package com.dl.videobrowser;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import javax.swing.RowFilter;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class VideoBrowserTestSuite {

    @Test
    void testSearchFilterRobustness() {
        String[] problemInputs = {
            "[", "]", "(", ")", "*", "+", "?", "\\", "[1080p]", "*.mp4", "movie (2024)", "special+case?"
        };

        DefaultTableModel model = new DefaultTableModel(
            new Object[][]{
                {"[1080p] Video.mp4", "00:05:00"},
                {"movie (2024).mkv", "01:30:00"},
                {"special+case?.avi", "00:10:00"}
            },
            new String[]{"File Name", "Duration"}
        );
        TableRowSorter<DefaultTableModel> sorter = new TableRowSorter<>(model);

        for (String input : problemInputs) {
            final String lower = input.toLowerCase();
            assertDoesNotThrow(() -> sorter.setRowFilter(new RowFilter<DefaultTableModel, Integer>() {
                @Override
                public boolean include(Entry<? extends DefaultTableModel, ? extends Integer> entry) {
                    for (int i = 0; i < entry.getValueCount(); i++) {
                        Object val = entry.getValue(i);
                        if (val != null && val.toString().toLowerCase().contains(lower)) {
                            return true;
                        }
                    }
                    return false;
                }
            }), "Search filter should survive query: " + input);
        }
        assertEquals(1, sorter.getViewRowCount(), "Exact match for special+case? should return 1 row");
    }

    @Test
    void testNullSafeSorting() {
        List<VideoBrowser.VideoInfo> list = new ArrayList<>();

        VideoBrowser.VideoInfo v1 = new VideoBrowser.VideoInfo();
        v1.fileName = "a.mp4";
        v1.videoCodec = "h264";
        v1.resolution = "1920x1080";

        VideoBrowser.VideoInfo v2 = new VideoBrowser.VideoInfo();
        v2.fileName = "b.mp4";
        v2.videoCodec = null;
        v2.resolution = null;

        VideoBrowser.VideoInfo v3 = new VideoBrowser.VideoInfo();
        v3.fileName = null;
        v3.videoCodec = "hevc";
        v3.resolution = "1280x720";

        list.add(v1);
        list.add(v2);
        list.add(v3);

        Comparator<VideoBrowser.VideoInfo> codecComp =
            Comparator.comparing(o -> o.videoCodec != null ? o.videoCodec.toLowerCase() : "");
        assertDoesNotThrow(() -> list.sort(codecComp));

        Comparator<VideoBrowser.VideoInfo> nameComp =
            Comparator.comparing(o -> o.fileName != null ? o.fileName.toLowerCase() : "");
        assertDoesNotThrow(() -> list.sort(nameComp));
    }

    @Test
    void testSmartNumericalComparators() {
        long s1 = VideoBrowser.parseSizeStringToKb("1,024 KB");
        long s2 = VideoBrowser.parseSizeStringToKb("250 KB");
        long s3 = VideoBrowser.parseSizeStringToKb("50 KB");
        assertEquals(1024L, s1);
        assertEquals(250L, s2);
        assertTrue(s3 < s2 && s2 < s1);
        assertEquals(0L, VideoBrowser.parseSizeStringToKb(null));
        assertEquals(0L, VideoBrowser.parseSizeStringToKb(""));

        long br1 = VideoBrowser.parseBitrateStringToKbps("1,200 kbps");
        long br2 = VideoBrowser.parseBitrateStringToKbps("300 kbps");
        assertTrue(br2 < br1);
        assertEquals(0L, VideoBrowser.parseBitrateStringToKbps(null));

        long d1 = VideoBrowser.parseDurationToSeconds("01:30:00");
        long d2 = VideoBrowser.parseDurationToSeconds("00:45:00");
        assertEquals(5400L, d1);
        assertTrue(d2 < d1);
        assertEquals(0L, VideoBrowser.parseDurationToSeconds("-01:00:00"));
        assertEquals(0L, VideoBrowser.parseDurationToSeconds("invalid"));
        assertEquals(0L, VideoBrowser.parseDurationToSeconds(null));

        long pFHD = VideoBrowser.calculatePixels("1920x1080");
        long pUpper = VideoBrowser.calculatePixels("1920X1080");
        long pSD = VideoBrowser.calculatePixels("640x480");
        assertTrue(pSD < pFHD);
        assertEquals(pFHD, pUpper);
        assertEquals(0L, VideoBrowser.calculatePixels(null));
        assertEquals(0L, VideoBrowser.calculatePixels("N/A"));
        assertEquals(0L, VideoBrowser.calculatePixels("-1920x1080"));
    }

    @Test
    void testJsonCompatibilityAndNullSafety() throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        mapper.configure(DeserializationFeature.ACCEPT_SINGLE_VALUE_AS_ARRAY, true);

        String json = """
            [
              {
                "fileName": "demo.mp4",
                "filePath": "C:\\\\Videos\\\\demo.mp4",
                "durationSeconds": 120.5,
                "videoCodec": "h264",
                "resolution": "1920x1080",
                "bitRate": 2500000,
                "fileSize": 37650000,
                "unknownField": "shouldNotCrash",
                "extraObject": {"key": 123}
              },
              null
            ]
            """;

        List<VideoBrowser.VideoInfo> loaded = mapper.readValue(json, new TypeReference<List<VideoBrowser.VideoInfo>>() {});
        loaded.removeIf(Objects::isNull);
        assertEquals(1, loaded.size());
        VideoBrowser.VideoInfo info = loaded.get(0);
        assertEquals("demo.mp4", info.fileName);
        assertEquals("C:\\Videos\\demo.mp4", info.filePath);
        assertEquals("h264", info.videoCodec);
        assertEquals("1920x1080", info.resolution);

        File temp = File.createTempFile("vb_test_", ".json");
        temp.deleteOnExit();
        mapper.writerWithDefaultPrettyPrinter().writeValue(temp, loaded);
        assertTrue(temp.exists() && temp.length() > 0);
        String exportedContent = Files.readString(temp.toPath());
        assertTrue(exportedContent.contains("demo.mp4"));
        assertTrue(exportedContent.contains("C:\\\\Videos\\\\demo.mp4"));
    }

    @Test
    void testDurationFormatting() {
        assertEquals("00:01:05", VideoBrowser.formatDuration(65.0));
        assertEquals("01:01:01", VideoBrowser.formatDuration(3661.0));
        assertEquals("00:00:00", VideoBrowser.formatDuration(0.0));
        assertEquals("00:00:00", VideoBrowser.formatDuration(-42.0));
        assertEquals("00:00:00", VideoBrowser.formatDuration(Double.NaN));
        assertEquals("00:00:00", VideoBrowser.formatDuration(Double.POSITIVE_INFINITY));
        assertEquals("100:00:00", VideoBrowser.formatDuration(360000.0));
    }

    @Test
    void testVideoTableModelRowMapping() {
        VideoBrowser.VideoInfo v1 = new VideoBrowser.VideoInfo();
        v1.fileName = "clip.mp4";
        v1.filePath = "/dirA/clip.mp4";

        VideoBrowser.VideoInfo v2 = new VideoBrowser.VideoInfo();
        v2.fileName = "clip.mp4";
        v2.filePath = "/dirB/clip.mp4";

        List<VideoBrowser.VideoInfo> rows = List.of(v1, v2);
        Object[][] data = {
            {"clip.mp4"},
            {"clip.mp4"}
        };
        VideoBrowser.VideoTableModel model = new VideoBrowser.VideoTableModel(data, new String[]{"File Name"}, rows);

        assertFalse(model.isCellEditable(0, 0));
        assertSame(v1, model.getVideoAt(0));
        assertSame(v2, model.getVideoAt(1));
        assertNull(model.getVideoAt(-1));
        assertNull(model.getVideoAt(2));
    }

    @Test
    void testBundledAppIconsAvailable() {
        var windowIcons = VideoBrowser.loadWindowIconImages();
        assertNotNull(windowIcons);
        assertFalse(windowIcons.isEmpty(), "Window icon images should load from bundled SVG/PNG");

        var taskbarIcon = VideoBrowser.loadTaskbarIconImage();
        assertNotNull(taskbarIcon, "Taskbar icon image should render from bundled SVG/PNG");
        assertTrue(taskbarIcon.getWidth(null) > 0 && taskbarIcon.getHeight(null) > 0);
    }
}
