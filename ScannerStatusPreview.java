package com.scanviewer;
import burp.api.montoya.MontoyaApi;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;

/** Synthetic traffic and native-editor placeholders; layout/color review only. */
public class ScannerStatusPreview {
    public static void main(String[] args) throws Exception {
        Object factory=RegressionTests.installTestMontoyaFactory();
        try { SwingUtilities.invokeAndWait(()->{try{render();}catch(Exception e){throw new RuntimeException(e);}}); }
        finally{RegressionTests.restoreTestMontoyaFactory(factory);}
    }
    static void render() throws Exception {
        var memory=new RegressionTests.MemoryPersistence();
        var request=RegressionTests.request("GET /items?id=123 HTTP/1.1\r\nHost: example.test\r\n\r\n");
        try(var store=new ScanSessionStore(memory.persistence(),RegressionTests.MemoryObject::newPersistedObject);
            var queue=new ScanQueue(store,()->{throw new AssertionError("No Scanner sends");},(m,e)->{},false)) {
            long session=store.queueSession(request,null);
            for(int i=0;i<90;i++) {
                var entry=store.recordRequest(RegressionTests.physicalOutbound(request,9000+i),request,session,i==89?"Macro all blocked before sending":null);
                if(i<87) {
                    int status=i<60?200:i<69?201:i<73?302:i<84?(i%2==0?403:401):503;
                    store.finishMacroExchange(entry.id(),RegressionTests.response("HTTP/1.1 "+status+" Sample\r\nContent-Type: text/plain\r\n\r\nsample"),25+i*3,null);
                } else if(i==88)store.finishMacroExchange(entry.id(),null,500,"No response recorded");
            }
            store.recordMacroExchange(session,"Login macro",1,request,RegressionTests.response("HTTP/1.1 200 OK\r\n\r\n"),20,null);
            store.recordMacroExchange(session,"Delete macro",1,request,RegressionTests.response("HTTP/1.1 204 No Content\r\n\r\n"),20,null);
            var apiMethod=RegressionTests.class.getDeclaredMethod("timelineApi",RegressionTests.MemoryPersistence.class);apiMethod.setAccessible(true);
            var panel=new ScanTimelinePanel((MontoyaApi)apiMethod.invoke(null,memory),store,queue);
            panel.addNotify();
            try {
                var tabs=(JTabbedPane)field(panel,"scanTabs");tabs.setSelectedIndex(1);
                for(int width:new int[]{1100,900,650}) {
                    panel.setSize(width,740);layout(panel);
                    ((JSplitPane)field(panel,"mainSplit")).setDividerLocation(390);layout(panel);
                    image(panel,"target/scanner-status-timeline-"+width+".png");
                }
                var strip=(ScannerStatusSummary)field(panel,"scannerStatusSummary");
                var snapshot=(ScannerStatusCounts.Snapshot)field(strip,"data");
                Object oldPanel=UIManager.get("Panel.background"), oldForeground=UIManager.get("Label.foreground"),oldDisabled=UIManager.get("Label.disabledForeground");
                try {
                    for(boolean dark:new boolean[]{false,true}) {
                        UIManager.put("Panel.background",dark?new Color(35,38,43):new Color(245,246,248));
                        UIManager.put("Label.foreground",dark?new Color(224,228,234):new Color(40,44,49));
                        UIManager.put("Label.disabledForeground",dark?new Color(155,162,172):new Color(105,112,121));
                        strip.showSession(session,snapshot,false);
                        for(int width:new int[]{1000,650,450}) {
                            strip.setSize(width,strip.getPreferredSize().height);layout(strip);
                            JPanel card=new JPanel(new BorderLayout());card.setBackground(UIManager.getColor("Panel.background"));
                            var picture=new BufferedImage(width,strip.getHeight()+12,BufferedImage.TYPE_INT_RGB);var g=picture.createGraphics();
                            try{g.setColor(card.getBackground());g.fillRect(0,0,picture.getWidth(),picture.getHeight());g.translate(0,6);strip.printAll(g);}finally{g.dispose();}
                            javax.imageio.ImageIO.write(picture,"png",new File("target/scanner-status-strip-"+(dark?"dark":"light")+"-"+width+".png"));
                        }
                    }
                } finally {UIManager.put("Panel.background",oldPanel);UIManager.put("Label.foreground",oldForeground);UIManager.put("Label.disabledForeground",oldDisabled);}
                strip.showSession(session,snapshot,false);
                panel.setVisible(false);
                var show=ScannerStatusSummary.class.getDeclaredMethod("showDetails");show.setAccessible(true);show.invoke(strip);
                var popup=(JPopupMenu)field(strip,"popup");var content=(Container)popup.getComponent(0);
                content.addNotify();try{content.setSize(content.getPreferredSize());layout(content);image(content,"target/scanner-status-details.png");}finally{content.removeNotify();}
                System.out.println("Preview: "+snapshot.total()+" Scanner rows; "+store.sessionEntries(session).size()+" total rows including macros; status strip height "+strip.getPreferredSize().height+" px.");
            }finally{panel.removeNotify();panel.close();}
        }
    }
    static Object field(Object object,String name)throws Exception{var f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);}
    static void layout(Container root){root.doLayout();for(Component child:root.getComponents())if(child instanceof Container container)layout(container);}
    static void image(Component root,String path)throws Exception{var image=new BufferedImage(root.getWidth(),root.getHeight(),BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();try{root.printAll(g);}finally{g.dispose();}javax.imageio.ImageIO.write(image,"png",new File(path));}
}
