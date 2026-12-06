package com.scanviewer;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import javax.imageio.ImageIO;
public final class CustomInsertionUiPreview {
    public static void main(String[] args) throws Exception {
        var previous = RegressionTests.installTestMontoyaFactory();
        var memory = new RegressionTests.MemoryPersistence();
        var method = RegressionTests.class.getDeclaredMethod("timelineApi", RegressionTests.MemoryPersistence.class); method.setAccessible(true);
        var api = (burp.api.montoya.MontoyaApi) method.invoke(null, memory);
        try (var store = new ScanSessionStore(memory.persistence(), RegressionTests.MemoryObject::newPersistedObject);
             var queue = new ScanQueue(store, () -> { throw new AssertionError("Unexpected Scanner start"); }, (m,e) -> {}, false)) {
            var request = RegressionTests.request("GET /users?id=42&name=sample HTTP/1.1\r\nHost: example.test\r\n\r\n");
            SwingUtilities.invokeAndWait(() -> {
                try {
                    var exchange = new HttpExchangePanel(api); exchange.enableByteSelection(api);
                    exchange.setExchange(request, null, "Request", "");
                    var panel = new QueueInsertionPointPanel(queue, exchange, api);
                    panel.useDraft((id, plan) -> {}); panel.setTarget(1, request, InsertionPlan.defaults(request), true);
                    var add = field(panel, "add", JButton.class); var insert = field(panel, "insert", JButton.class);
                    for (int width : new int[]{280, 360}) {
                        panel.setSize(width, 720); layout(panel); layout(panel);
                        for (var button : new JButton[]{add, insert}) {
                            var bounds = SwingUtilities.convertRectangle(button.getParent(), button.getBounds(), panel);
                            if (!panel.getBounds().contains(bounds) || button.getParent() instanceof JPopupMenu)
                                throw new AssertionError("Custom insertion action is clipped or hidden: " + button.getText());
                        }
                        var image = new BufferedImage(width, 720, BufferedImage.TYPE_INT_RGB);
                        var graphics = image.createGraphics(); panel.paint(graphics); graphics.dispose();
                        ImageIO.write(image, "png", Path.of("target/custom-insertion-ui-" + width + ".png").toFile());
                    }
                    add.doClick(); if (!exchange.bytePositionsVisible()) throw new AssertionError("Custom button did not open Byte positions");
                    panel.setWaiting(false);
                    if (add.isEnabled() || insert.isEnabled()) throw new AssertionError("Completed/cancelled scope is not locked");
                    panel.removeNotify();
                    System.out.println("Custom § and Insert § visible at 280/360 px; opens Byte positions; scan-history controls remain locked.");
                } catch (Exception error) { throw new IllegalStateException(error); }
            });
        } finally { RegressionTests.restoreTestMontoyaFactory(previous); }
    }
    private static void layout(Container parent) { parent.doLayout(); for (Component child : parent.getComponents()) if (child instanceof Container container) layout(container); }
    private static <T> T field(Object owner, String name, Class<T> type) throws Exception { var f = owner.getClass().getDeclaredField(name); f.setAccessible(true); return type.cast(f.get(owner)); }
}
