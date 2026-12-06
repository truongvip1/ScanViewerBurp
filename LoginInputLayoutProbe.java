package com.scanviewer;
import javax.swing.*;
import java.awt.*;
public class LoginInputLayoutProbe {
 static void layout(Container parent) { parent.doLayout(); for(Component child:parent.getComponents()) if(child instanceof Container next) layout(next); }
 static void dump(Component c, String space) { System.out.println(space+c.getClass().getSimpleName()+" "+c.getBounds()+" visible="+c.isVisible()+" preferred="+c.getPreferredSize()); if(c instanceof Container p) for(Component ch:p.getComponents()) dump(ch,space+" "); }
 public static void main(String[] args) throws Exception { SwingUtilities.invokeAndWait(()->{var p=new LoginInputEncoding("");p.setDestination(null,true,null);p.setSize(560,230);layout(p);dump(p,"");}); }
}
