package com.scanviewer;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;

/** Offscreen UI preview using synthetic samples only. */
public final class MacroBindingPreview {
    public static void main(String[] args) throws Exception {
        Object factory = RegressionTests.installTestMontoyaFactory();
        try { SwingUtilities.invokeAndWait(() -> { try { render(); } catch (Exception e) { throw new RuntimeException(e); } }); }
        finally { RegressionTests.restoreTestMontoyaFactory(factory); }
    }
    private static void render() throws Exception {
        var memory = new RegressionTests.MemoryPersistence();
        var profile = new LoginMacroStore(memory.persistence(), RegressionTests.MemoryObject::newPersistedObject);
        var first = RegressionTests.request("POST /login HTTP/1.1\r\nHost: example.test\r\nContent-Type: application/json\r\n\r\n{\"username\":\"demo\"}");
        var second = RegressionTests.request("POST /items HTTP/1.1\r\nHost: example.test\r\nAuthorization: Bearer saved\r\nX-CSRF: saved\r\nContent-Type: application/json\r\n\r\n{\"name\":\"demo\"}");
        profile.addRequestResponses(List.of(RegressionTests.exchange(first, RegressionTests.response("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n\r\n{\"token\":\"example-token\",\"csrf\":\"example-csrf\"}")), RegressionTests.exchange(second, null)));
        long source = profile.snapshot().steps().get(0).id(), target = profile.snapshot().steps().get(1).id();
        profile.saveBindings(List.of(
                new LoginMacroStore.Binding(0,target,LoginMacroStore.TargetLocation.HEADER,"Authorization",LoginMacroStore.SourceKind.RESPONSE_JSON,source,"$.token",""),
                new LoginMacroStore.Binding(0,target,LoginMacroStore.TargetLocation.HEADER,"X-CSRF",LoginMacroStore.SourceKind.RESPONSE_JSON,source,"$.csrf",""),
                new LoginMacroStore.Binding(0,LoginMacroStore.AUDIT_REQUEST,LoginMacroStore.TargetLocation.HEADER,"Authorization",LoginMacroStore.SourceKind.RESPONSE_JSON,source,"$.token","")));
        var apiMethod = RegressionTests.class.getDeclaredMethod("timelineApi", RegressionTests.MemoryPersistence.class); apiMethod.setAccessible(true);
        var api = (burp.api.montoya.MontoyaApi) apiMethod.invoke(null,memory);
        var constructor = LoginMacroFlowDialog.class.getDeclaredConstructor(Window.class, burp.api.montoya.MontoyaApi.class, LoginMacroStore.class,
                LoginMacroStore.Snapshot.class, LoginMacroStore.MacroStep.class, int.class, LoginMacroStore.MacroStep.class, List.class);
        constructor.setAccessible(true);
        var dialog = constructor.newInstance(null,api,profile,profile.snapshot(),profile.snapshot().steps().get(1),1,null,List.of());
        try {
            Object row = ((List<?>) field(dialog,"bindingRows")).get(0);
            var key = (JComboBox<Object>) field(row,"target");
            for(int i=0;i<key.getItemCount();i++) if(key.getItemAt(i) instanceof LoginMacroRequestParser.Value value && value.location()==LoginMacroStore.TargetLocation.HEADER && value.name().equalsIgnoreCase("Authorization")) { key.setSelectedIndex(i); break; }
            var values=(JComboBox<Object>)field(row,"sourceValue");
            for(int i=0;i<values.getItemCount();i++) if(values.getItemAt(i).toString().contains("token")) { values.setSelectedIndex(i); break; }
            key.setRenderer(new DefaultListCellRenderer());values.setRenderer(new DefaultListCellRenderer());
            var restore=LoginMacroFlowDialog.class.getDeclaredMethod("restoreBindingPresentation");restore.setAccessible(true);restore.invoke(dialog);
            var component=(JLabel)key.getRenderer().getListCellRendererComponent(new JList<>(),key.getSelectedItem(),0,false,false);
            if(!component.getText().contains("Bound") || !component.getForeground().equals(MacroBindingColors.bound()))
                throw new AssertionError("Bind values must restore its bound renderer after theme replacement");
            renderCategories(key.getRenderer());
            dialog.addNotify();
            render(dialog,1050,570,"target/macro-bind-earlier-bound.png");
            render(dialog,700,520,"target/macro-bind-earlier-bound-narrow.png");
            System.out.println("Binding overview preview: " + ((JTable)field(dialog,"existingTable")).getRowCount() + " saved targets; " + ((JLabel)field(row,"bindingState")).getText());
        } finally { dialog.dispose(); }
    }
    private static void render(LoginMacroFlowDialog dialog,int width,int height,String path) throws Exception {
        var root=dialog.getContentPane(); root.setSize(width,height); layout(root);
        var image=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB); var g=image.createGraphics();
        try { root.printAll(g); } finally { g.dispose(); }
        ImageIO.write(image,"png",Path.of(path).toFile());
    }
    private static Object field(Object owner,String name) throws Exception { var f=owner.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(owner); }
    private static void layout(Container root) { root.doLayout(); for(Component child:root.getComponents()) if(child instanceof Container nested) layout(nested); }
    private static void renderCategories(ListCellRenderer<? super Object> renderer) throws Exception {
        var entries=new Object[]{
            new LoginMacroRequestParser.Value(LoginMacroStore.TargetLocation.PATH_SEGMENT,"2/3","user-42"),
            new LoginMacroRequestParser.Value(LoginMacroStore.TargetLocation.URL_PARAMETER,"next","/account?q=hello"),
            new LoginMacroRequestParser.Value(LoginMacroStore.TargetLocation.HEADER,"Authorization","Bearer saved"),
            new LoginMacroRequestParser.Value(LoginMacroStore.TargetLocation.COOKIE_PARAMETER,"session","sid%3Dexample"),
            new LoginMacroRequestParser.Value(LoginMacroStore.TargetLocation.BODY_PARAMETER,"username","demo"),
            new LoginMacroRequestParser.Value(LoginMacroStore.TargetLocation.JSON_PATH,"$.user.id","42"),
            new LoginMacroRequestParser.Value(LoginMacroStore.TargetLocation.URL_PARAMETER,"tag","two",2,2)};
        Object panel=UIManager.get("Panel.background");
        try {
            for(boolean dark:new boolean[]{false,true}) {
                UIManager.put("Panel.background",dark?new Color(35,38,43):new Color(245,246,248));
                var list=new JList<Object>(entries);list.setCellRenderer(renderer);list.setFixedCellHeight(31);
                list.setBackground(dark?new Color(35,38,43):Color.WHITE);list.setForeground(dark?new Color(225,228,234):new Color(38,42,47));
                list.setSize(760,entries.length*31);list.doLayout();
                var image=new BufferedImage(760,entries.length*31,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();
                try{list.printAll(g);}finally{g.dispose();}
                ImageIO.write(image,"png",Path.of("target/parsed-key-categories-"+(dark?"dark":"light")+".png").toFile());
            }
        } finally { UIManager.put("Panel.background",panel); }
    }
}
