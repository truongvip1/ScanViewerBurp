package com.scanviewer;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.*;
import javax.imageio.ImageIO;

/** Offscreen visual preview with synthetic messages; never sends traffic. */
public final class SlowResponsePreview {
    public static void main(String[] args) throws Exception {
        var factory = RegressionTests.installTestMontoyaFactory();
        try {
            SwingUtilities.invokeAndWait(() -> {
                try { render(false); render(true); }
                catch (Exception error) { throw new RuntimeException(error); }
            });
        } finally { RegressionTests.restoreTestMontoyaFactory(factory); }
    }
    static void render(boolean dark) throws Exception {
        Color background = dark ? new Color(36, 38, 42) : Color.WHITE;
        Color foreground = dark ? new Color(224, 225, 228) : new Color(35, 36, 40);
        UIManager.put("Table.background", background); UIManager.put("Table.foreground", foreground);
        UIManager.put("Table.selectionBackground", dark ? new Color(53, 81, 113) : new Color(200, 218, 242));
        UIManager.put("Table.selectionForeground", foreground);
        var memory = new RegressionTests.MemoryPersistence();
        var apiMethod = RegressionTests.class.getDeclaredMethod("timelineApi", RegressionTests.MemoryPersistence.class); apiMethod.setAccessible(true);
        var api = (burp.api.montoya.MontoyaApi) apiMethod.invoke(null, memory);
        try (var store = new ScanSessionStore(memory.persistence(), RegressionTests.MemoryObject::newPersistedObject);
             var queue = new ScanQueue(store, () -> { throw new AssertionError("No scan permitted"); }, (m,e) -> {}, false)) {
            var panel = new ScanTimelinePanel(api, store, queue);
            try {
                var model = new ScanRequestTableModel(); long[] times = {120, 1980, 2300, 4800, 5400, 11000, -1, -1};
                String[] names = {"fast", "normal", "slow", "slow-login", "very-slow", "very-slow-delete", "pending", "unknown-time"};
                for (int i = 0; i < times.length; i++) {
                    var request = RegressionTests.request("GET /api/" + names[i] + " HTTP/1.1\r\nHost: example.test\r\n\r\n");
                    var entry = new ScanRequestEntry(i+1, null, 1, request, "GET /api/" + names[i],
                            new PayloadInfo("", i == 3 ? "Login macro step 1" : i == 5 ? "Delete macro step 1" : "Unknown"));
                    if (i != 6) entry.complete(RegressionTests.response("HTTP/1.1 " + (i == 5 ? "503 Unavailable" : "200 OK") + "\r\n\r\nok"), times[i], null);
                    model.add(entry.snapshot());
                }
                var tableMethod = ScanTimelinePanel.class.getDeclaredMethod("tablePanel", ScanRequestTableModel.class); tableMethod.setAccessible(true);
                var scroll = (JScrollPane) tableMethod.invoke(panel, model);
                var table = (JTable) scroll.getViewport().getView();
                var keep = Set.of(0,1,2,3,6,7,8);
                for (int i = table.getColumnCount()-1; i >= 0; i--) if (!keep.contains(table.getColumnModel().getColumn(i).getModelIndex())) table.removeColumn(table.getColumnModel().getColumn(i));
                table.setRowHeight(30); table.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN); scroll.getViewport().setBackground(background);
                JPanel root = new JPanel(new BorderLayout(8,8)); root.setBackground(background); root.setBorder(BorderFactory.createEmptyBorder(10,10,10,10));
                JLabel title = new JLabel((dark ? "Dark" : "Light") + " theme · Slow >= 2,000 ms · Very slow >= 5,000 ms"); title.setForeground(foreground); root.add(title,BorderLayout.NORTH);
                root.add(scroll,BorderLayout.CENTER); root.setSize(1020, 330); layout(root);
                var image = new BufferedImage(root.getWidth(), root.getHeight(), BufferedImage.TYPE_INT_RGB);
                var graphics = image.createGraphics(); try { root.printAll(graphics); } finally { graphics.dispose(); }
                ImageIO.write(image,"png",Path.of("target", "slow-response-colors-" + (dark ? "dark" : "light") + ".png").toFile());
            } finally { panel.close(); }
        }
    }
    static void layout(Container root) { root.doLayout(); for (Component child : root.getComponents()) if (child instanceof Container nested) layout(nested); }
}
