package com.scanviewer;

import burp.api.montoya.MontoyaApi;
import burp.api.montoya.persistence.Persistence;
import burp.api.montoya.persistence.PersistedObject;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.*;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.*;

public class QueueUiReview {
    static Object call(String name, Object... args) throws Exception {
        for (Method method : RegressionTests.class.getDeclaredMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == args.length) {
                method.setAccessible(true);
                return method.invoke(null, args);
            }
        }
        throw new NoSuchMethodException(name);
    }
    static void layout(Component component) {
        if (component instanceof Container container) {
            container.doLayout();
            for (Component child : container.getComponents()) layout(child);
        }
    }
    static void assertControls(Component component) {
        if (!component.isVisible()) return;
        if (component instanceof JButton button) {
            Rectangle bounds = button.getBounds();
            if (!new Rectangle(button.getParent().getSize()).contains(bounds))
                throw new AssertionError("Clipped button " + button.getText() + " " + bounds);
        }
        if (component instanceof Container container)
            for (Component child : container.getComponents()) assertControls(child);
    }
    static void darkTheme() {
        UIManager.put("Panel.background", new Color(38, 40, 44));
        UIManager.put("Label.foreground", new Color(225, 228, 233));
        UIManager.put("Button.background", new Color(52, 55, 60));
        UIManager.put("Button.foreground", new Color(225, 228, 233));
        UIManager.put("Table.background", new Color(30, 33, 37));
        UIManager.put("Table.foreground", new Color(225, 228, 233));
        UIManager.put("Table.selectionBackground", new Color(48, 80, 120));
        UIManager.put("Table.selectionForeground", Color.WHITE);
        UIManager.put("TableHeader.background", new Color(44, 47, 52));
        UIManager.put("TableHeader.foreground", new Color(225, 228, 233));
        UIManager.put("TextArea.foreground", new Color(225, 228, 233));
        UIManager.put("Viewport.background", new Color(30, 33, 37));
        UIManager.put("Separator.foreground", new Color(64, 67, 72));
    }
    public static void main(String[] args) throws Exception {
        UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        RegressionTests.installTestMontoyaFactory();
        Class<?> memoryType = Class.forName("com.scanviewer.RegressionTests$MemoryPersistence");
        Constructor<?> constructor = memoryType.getDeclaredConstructor(); constructor.setAccessible(true);
        Object memory = constructor.newInstance();
        Method persistence = memoryType.getDeclaredMethod("persistence"); persistence.setAccessible(true);
        Class<?> objectType = Class.forName("com.scanviewer.RegressionTests$MemoryObject");
        Method factory = objectType.getDeclaredMethod("newPersistedObject"); factory.setAccessible(true);
        try (var store = new ScanSessionStore((Persistence) persistence.invoke(memory), () -> {
            try { return (PersistedObject) factory.invoke(null); } catch (Exception e) { throw new RuntimeException(e); }
        }); var queue = new ScanQueue(store, () -> { throw new AssertionError("Unexpected Scanner call"); }, (m,e) -> {}, false)) {
            String[] methods = {"GET","POST","DELETE","PUT","PATCH","OPTIONS","HEAD","GET","POST"};
            String[] paths = {"/api/users/42","/api/orders","/api/sessions/5","/api/profile","/api/settings","/api/reports","/health","/api/invoices","/api/exports"};
            int[] statuses = {200,201,204,302,401,403,503,0,200};
            for (int index = 0; index < methods.length; index++) {
                var request = (burp.api.montoya.http.message.requests.HttpRequest) call("request",
                        methods[index] + " " + paths[index] + " HTTP/1.1\r\nHost: example.test\r\n\r\n");
                var response = statuses[index] == 0 ? null : (burp.api.montoya.http.message.responses.HttpResponse) call("response",
                        "HTTP/1.1 " + statuses[index] + " Sample\r\n\r\n");
                store.queueSession(request, response);
            }
            ScanQueueState[] states = {ScanQueueState.COMPLETED,ScanQueueState.RUNNING,ScanQueueState.CANCELLED,
                    ScanQueueState.QUEUED,ScanQueueState.AUTHENTICATING,ScanQueueState.QUEUED,
                    ScanQueueState.FAILED,ScanQueueState.QUEUED,ScanQueueState.UNKNOWN_DISPATCH};
            String[] messages = {"Audit finished","Auditing insertion points","Cancelled by user","Waiting for current audit",
                    "Login step 2 of 3","Waiting for current audit","Network error while contacting target","No response included","Previous dispatch requires review"};
            for (int index = 0; index < states.length; index++) store.setQueueState(index + 1, states[index], messages[index]);
            queue.poll();
            MontoyaApi api = (MontoyaApi) call("timelineApi", memory);
            for (boolean dark : List.of(false, true)) {
                if (dark) SwingUtilities.invokeAndWait(QueueUiReview::darkTheme);
                for (int width : List.of(1160, 900)) SwingUtilities.invokeAndWait(() -> {
                    try {
                        ScanQueuePanel panel = new ScanQueuePanel(api, queue);
                        JDialog window = new JDialog((Frame) null, "Queue UI verification");
                        window.setContentPane(panel);
                        window.setSize(width, 600);
                        window.addNotify();
                        panel.setSize(width, 600);
                        for (int pass = 0; pass < 6; pass++) layout(panel);
                        Field tableField = ScanQueuePanel.class.getDeclaredField("table"); tableField.setAccessible(true);
                        JTable table = (JTable) tableField.get(panel); table.setRowSelectionInterval(3, 3);
                        assertControls(panel);
                        if (table.getColumnModel().getTotalColumnWidth() > table.getWidth())
                            throw new AssertionError("Table columns exceed the viewport");
                        BufferedImage image = new BufferedImage(width, 600, BufferedImage.TYPE_INT_RGB);
                        Graphics2D graphics = image.createGraphics(); panel.printAll(graphics); graphics.dispose();
                        ImageIO.write(image, "png", new File("target/queue-review/" + (dark ? "dark" : "light") + "-" + width + ".png"));
                        System.out.println("QUEUE_UI_VERIFIED width=" + width + " dark=" + dark + " rows=" + table.getRowCount());
                        window.dispose();
                    } catch (Exception e) { throw new RuntimeException(e); }
                });
            }
        }
        System.exit(0);
    }
}
