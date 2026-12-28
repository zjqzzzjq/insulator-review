package com.insulator.desktop;

import javafx.scene.Scene;
import javafx.scene.web.WebView;
import javafx.stage.Screen;
import javafx.stage.Stage;

public final class MainWindow {
    private MainWindow(){}
    public static WebView create(Stage stage,int port,DesktopBridge bridge){
        WebView view=new WebView();view.setContextMenuEnabled(false);view.getEngine().setJavaScriptEnabled(true);
        view.getEngine().getLoadWorker().stateProperty().addListener((obs,old,state)->{
            if(state==javafx.concurrent.Worker.State.SUCCEEDED&&DesktopLauncher.isAppPage(view.getEngine().getLocation(),port))
                ((netscape.javascript.JSObject)view.getEngine().executeScript("window")).setMember("insulatorBridge",bridge);
        });
        view.getEngine().load("http://127.0.0.1:"+port+"/app/index.html");
        var bounds=Screen.getPrimary().getVisualBounds();
        double width=Math.min(1240,Math.max(900,bounds.getWidth()*.88));
        double height=Math.min(820,Math.max(580,bounds.getHeight()*.88));
        stage.setScene(new Scene(view,width,height));stage.setMinWidth(Math.min(960,width));stage.setMinHeight(Math.min(620,height));
        stage.setFullScreen(false);stage.setMaximized(false);
        stage.setX(bounds.getMinX()+(bounds.getWidth()-width)/2);stage.setY(bounds.getMinY()+(bounds.getHeight()-height)/2);return view;
    }
}
