package com.scanviewer;
import java.lang.reflect.*;
public final class AuthMatrixUiCheck {
 public static void main(String[] args) throws Exception {
  Method setup=RegressionTests.class.getDeclaredMethod("installTestMontoyaFactory"); setup.setAccessible(true);
  Object previous=setup.invoke(null);
  try {
   for(String name:new String[]{"testAuthMatrixLoginFrequencyUi","testAuthMatrixPresentationDistinguishesProgressAndAssessment","testAuthMatrixReplayAndQueueCoordination"}) {
    Method check=RegressionTests.class.getDeclaredMethod(name); check.setAccessible(true);
    try { check.invoke(null); } catch(InvocationTargetException error) { throw new RuntimeException(error.getCause()); }
    System.out.println(name+": passed");
   }
  } finally { Method restore=RegressionTests.class.getDeclaredMethod("restoreTestMontoyaFactory",Object.class); restore.setAccessible(true);restore.invoke(null,previous); }
 }
}
