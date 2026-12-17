package com.scanviewer;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.io.File;
import java.util.List;

/** Synthetic editor components for checking the binding toolbar layout only. */
public class MacroRequestBindingPreview {
    public static void main(String[] args) throws Exception {
        Object factory = RegressionTests.installTestMontoyaFactory();
        try { SwingUtilities.invokeAndWait(() -> { try { render(); } catch (Exception e) { throw new RuntimeException(e); } }); }
        finally { RegressionTests.restoreTestMontoyaFactory(factory); }
    }
    static void render() throws Exception {
        var memory = new RegressionTests.MemoryPersistence();
        var profile = new LoginMacroStore(memory.persistence(), RegressionTests.MemoryObject::newPersistedObject);
        var request = RegressionTests.request("POST /items?csrf=example HTTP/1.1\r\nHost: example.test\r\nAuthorization: Bearer example\r\nContent-Type: application/json\r\n\r\n{\"name\":\"Example item\"}");
        profile.addRequestResponses(List.of(RegressionTests.exchange(request, null), RegressionTests.exchange(request, null)));
        long step = profile.snapshot().steps().get(1).id();
        profile.saveBindings(List.of(
            new LoginMacroStore.Binding(0,step,LoginMacroStore.TargetLocation.HEADER,"Authorization",LoginMacroStore.SourceKind.RESPONSE_JSON,1,"$.access_token",""),
            new LoginMacroStore.Binding(0,step,LoginMacroStore.TargetLocation.HEADER,"X-CSRF",LoginMacroStore.SourceKind.RESPONSE_JSON,1,"$.csrf",""),
            new LoginMacroStore.Binding(0,step,LoginMacroStore.TargetLocation.URL_PARAMETER,"csrf",LoginMacroStore.SourceKind.RESPONSE_JSON,1,"$.csrf","")));
        var fakeClass=Class.forName("com.scanviewer.MacroRequestBindingsRegression$FakeEditors");
        var constructor=fakeClass.getDeclaredConstructor();constructor.setAccessible(true);Object fake=constructor.newInstance();
        var apiMethod=fakeClass.getDeclaredMethod("api");apiMethod.setAccessible(true);
        var api=(burp.api.montoya.MontoyaApi)apiMethod.invoke(fake);
        var exchange=new HttpExchangePanel(api,true);
        exchange.setExchange(request,null,"Step 2","No saved response sample");
        var view=new MacroRequestBindingView(exchange,profile,false,b -> {});view.update(request,profile.snapshot(),step);
        var rootField=fakeClass.getDeclaredField("root");rootField.setAccessible(true);JPanel nativeRoot=(JPanel)rootField.get(fake);
        var textField=fakeClass.getDeclaredField("text");textField.setAccessible(true);JTextArea text=(JTextArea)textField.get(fake);
        nativeRoot.removeAll();nativeRoot.setLayout(new BorderLayout());nativeRoot.add(new JScrollPane(text));
        JPanel root=new JPanel(new BorderLayout(5,5));root.setBorder(BorderFactory.createEmptyBorder(8,8,8,8));
        root.add(new JLabel("Click a highlighted bound field to inspect; double-click to edit."),BorderLayout.NORTH);
        root.add(exchange,BorderLayout.CENTER);root.add(new JButton("Save request"),BorderLayout.SOUTH);
        root.addNotify();
        try {
            for(int width:new int[]{1050,880}) {
                root.setSize(width,500);layout(root);
                var splitField=HttpExchangePanel.class.getDeclaredField("split");splitField.setAccessible(true);
                ((JSplitPane)splitField.get(exchange)).setDividerLocation(.53);layout(root);
                var image=new BufferedImage(width,500,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();
                try{root.printAll(g);}finally{g.dispose();}
                ImageIO.write(image,"png",new File("target/macro-request-bindings-"+width+".png"));
            }
            var popupField=MacroRequestBindingView.class.getDeclaredField("bindingsPopup");popupField.setAccessible(true);
            var scrollField=MacroRequestBindingView.class.getDeclaredField("bindingScroll");scrollField.setAccessible(true);
            ((JScrollPane)scrollField.get(view)).setPreferredSize(new Dimension(720,124));
            var popup=(JPopupMenu)popupField.get(view);var content=(Container)popup.getComponent(0);
            content.addNotify();
            try {
                content.setSize(content.getPreferredSize());layout(content);
                var image=new BufferedImage(content.getWidth(),content.getHeight(),BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();
                try{content.printAll(g);}finally{g.dispose();}
                ImageIO.write(image,"png",new File("target/macro-bound-fields-dropdown.png"));
            } finally { content.removeNotify(); }
        } finally { root.removeNotify(); }
    }
    static void layout(Container root) { root.doLayout();for(Component child:root.getComponents())if(child instanceof Container nested)layout(nested); }
}
