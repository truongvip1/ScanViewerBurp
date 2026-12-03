package com.scanviewer;
import java.lang.reflect.*;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.List;
import java.util.function.Function;
import burp.api.montoya.MontoyaApi;
import burp.api.montoya.http.message.requests.HttpRequest;
public class BindingSetupReview {
    static Object call(String name,Object... args)throws Exception {
        for(Method m:RegressionTests.class.getDeclaredMethods()) if(m.getName().equals(name)&&m.getParameterCount()==args.length) {
            m.setAccessible(true); return m.invoke(null,args);
        }
        throw new NoSuchMethodException(name);
    }
    static void collect(Component c,List<JTextArea> areas) {
        if(c instanceof JTextArea text) areas.add(text);
        if(c instanceof Container box) for(Component child:box.getComponents())collect(child,areas);
    }
    public static void main(String[] args)throws Exception {
        RegressionTests.installTestMontoyaFactory();
        Class<?> memoryClass=Class.forName("com.scanviewer.RegressionTests$MemoryPersistence");
        Constructor<?> memoryConstructor=memoryClass.getDeclaredConstructor();memoryConstructor.setAccessible(true);
        Object memory=memoryConstructor.newInstance();
        MontoyaApi api=(MontoyaApi)call("timelineApi",memory);
        Method persistence=memoryClass.getDeclaredMethod("persistence");persistence.setAccessible(true);
        Class<?> objectClass=Class.forName("com.scanviewer.RegressionTests$MemoryObject");
        Method factory=objectClass.getDeclaredMethod("newPersistedObject");factory.setAccessible(true);
        LoginMacroStore profile=new LoginMacroStore((burp.api.montoya.persistence.Persistence)persistence.invoke(memory),()->{
            try{return (burp.api.montoya.persistence.PersistedObject)factory.invoke(null);}catch(Exception e){throw new RuntimeException(e);}
        });
        HttpRequest first=(HttpRequest)call("request","GET /login HTTP/1.1\r\nHost: example.test\r\n\r\n");
        HttpRequest next=(HttpRequest)call("request","GET /next HTTP/1.1\r\nHost: example.test\r\nX-Token: stale\r\n\r\n");
        String response="HTTP/1.1 302 Found\r\nLocation: /next?q=A%26B%2BC\r\n\r\n";
        profile.addRequestResponses(List.of(
            (burp.api.montoya.http.message.HttpRequestResponse)call("exchange",first,call("response",response)),
            (burp.api.montoya.http.message.HttpRequestResponse)call("exchange",next,call("response","HTTP/1.1 200 OK\r\n\r\n"))));
        var steps=profile.snapshot().steps();
        int start=response.indexOf("A%26B");
        var rule=LoginMacroRegex.fromSelection(response,start,start+"A%26B%2BC".length());
        profile.saveBinding(new LoginMacroStore.Binding(0,steps.get(1).id(),LoginMacroStore.TargetLocation.HEADER,"X-Token",
            LoginMacroStore.SourceKind.RESPONSE_REGEX,steps.get(0).id(),rule.expression(),"",rule.group(),false,"FORM","","",""));
        Constructor<LoginMacroDialog> constructor=LoginMacroDialog.class.getDeclaredConstructor(Window.class,MontoyaApi.class,LoginMacroStore.class,List.class,Long.class,Function.class);
        constructor.setAccessible(true);
        LoginMacroDialog[] dialog=new LoginMacroDialog[1];
        SwingUtilities.invokeAndWait(()->{try{dialog[0]=constructor.newInstance(null,api,profile,List.of(),null,null);}catch(Exception e){throw new RuntimeException(e);}});
        SwingUtilities.invokeLater(()->{
            Timer finish=new Timer(2200,event->{
                for(Window window:Window.getWindows()) if(window instanceof JDialog modal && modal.isVisible()&&modal.getTitle().equals("Edit macro binding")){
                    try {
                        List<JTextArea> areas=new java.util.ArrayList<>(); collect(modal,areas);
                        boolean verified=areas.stream().anyMatch(area->area.getText().contains("Verified on sample")&&area.getText().contains("A&B+C"));
                        System.out.println("BINDING_UI_VERIFIED="+verified+" SIZE="+modal.getSize());
                        BufferedImage image=new BufferedImage(modal.getWidth(),modal.getHeight(),BufferedImage.TYPE_INT_RGB);
                        Graphics2D graphics=image.createGraphics();modal.printAll(graphics);graphics.dispose();
                        javax.imageio.ImageIO.write(image,"png",new File("target/binding-review/setup.png"));
                        if(!verified)throw new AssertionError("Binding preview did not show the decoded value");
                    }catch(Exception e){e.printStackTrace();}
                    finally{modal.dispose();}
                }
                dialog[0].dispose();
            });
            finish.setRepeats(false);finish.start();
            try {Method edit=LoginMacroDialog.class.getDeclaredMethod("editBinding",LoginMacroStore.Binding.class);edit.setAccessible(true);edit.invoke(dialog[0],profile.snapshot().bindings().get(0));}
            catch(Exception e){e.printStackTrace();}
        });
        Thread.sleep(3500);
        for(Window window:Window.getWindows())window.dispose();
        System.exit(0);
    }
}
