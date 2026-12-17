package com.scanviewer;
import java.util.*;
import javax.swing.*;

/** Synthetic review of display order and row-to-binding actions; not a network test. */
public class BindingUiOrderReview {
    static LoginMacroStore.Binding binding(long id, long target, long source) {
        return new LoginMacroStore.Binding(id,target,LoginMacroStore.TargetLocation.HEADER,"X-"+id,LoginMacroStore.SourceKind.RESPONSE_JSON,source,"$.id","");
    }
    public static void main(String[] args) throws Exception {
        var steps=new ArrayList<LoginMacroStore.MacroStep>();
        for(int i=0;i<12;i++)steps.add(new LoginMacroStore.MacroStep(500-i,null,null));
        var bindings=List.of(binding(1,489,500),binding(20,499,499),binding(5,499,500),binding(30,500,500),binding(2,-1,489),binding(3,-1,500));
        var snapshot=new LoginMacroStore.Snapshot(false,List.copyOf(steps),bindings,"",LoginMacroStore.Settings.defaults(),false,1);
        var original=List.copyOf(bindings);
        var model=new LoginMacroDialog.BindingModel();model.set(snapshot);
        check(ids(model).equals(List.of(30L,5L,20L,1L,3L,2L)),"Display order must follow target step, source step and numeric position past Step 10");
        check(bindings.equals(original),"Display sorting must not reorder execution configuration");
        Collections.swap(steps,0,11);
        model.set(new LoginMacroStore.Snapshot(false,List.copyOf(steps),bindings,"",LoginMacroStore.Settings.defaults(),false,2));
        check(ids(model).equals(List.of(1L,20L,5L,30L,2L,3L)),"Reordering steps must update binding order by their new displayed position");
        model.focus(LoginMacroStore.AUDIT_REQUEST);
        long[] selected={0};model.enableIdColumn((bound, enabled)->selected[0]=bound.id());model.setIdSelection(null,true);
        model.setValueAt(true,0,model.getColumnCount()-1);
        check(selected[0]==2,"A reordered checkbox must update the displayed binding ID");
        var json=new LoginMacroStore.Binding(90,500,LoginMacroStore.TargetLocation.JSON_PATH,"$.user.id",LoginMacroStore.SourceKind.RESPONSE_JSON,499,"$.id","");
        check(MacroBindingPresentation.target(List.of(json),500,LoginMacroStore.TargetLocation.JSON_PATH,"$[\"user\"][\"id\"]").id()==90,"Parsed JSON path aliases must show the saved binding");
        SwingUtilities.invokeAndWait(()->{
            JLabel row=new JLabel("Bound");var normal=row.getFont();
            MacroBindingColors.parsedKey(row,true,false);
            check(row.getFont().isBold() && !row.getBackground().equals(UIManager.getColor("List.background")),"Bound parsed keys need a tint and bold label");
            JLabel selectedRow=new JLabel("Bound");var selection=UIManager.getColor("List.selectionBackground");selectedRow.setBackground(selection);
            MacroBindingColors.parsedKey(selectedRow,true,true);
            check(selectedRow.getBackground().equals(selection),"Selected keys must retain native selection contrast");
        });
        System.out.println("UI review passed: ascending target/source steps, Step 12, step reordering, original execution order, checkbox binding ID, parsed JSON aliases and selection contrast.");
    }
    static List<Long> ids(LoginMacroDialog.BindingModel model){var result=new ArrayList<Long>();for(int i=0;i<model.getRowCount();i++)result.add(model.at(i).id());return result;}
    static void check(boolean value,String text){if(!value)throw new AssertionError(text);}
}
