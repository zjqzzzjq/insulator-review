package com.insulator.desktop;

import com.insulator.InsulatorApplication;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.concurrent.Worker;
import javafx.scene.Scene;
import javafx.scene.web.WebView;
import javafx.stage.Screen;
import javafx.stage.Stage;
import netscape.javascript.JSObject;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

public class DesktopLauncher extends Application {
    static ConfigurableApplicationContext context;
    private DesktopBridge bridge;
    private int port;
    public static void main(String[] args){System.setProperty("java.awt.headless","false");context=new SpringApplicationBuilder(InsulatorApplication.class).headless(false).run(args);Application.launch(args);}
    @Override public void start(Stage stage){
        port=((WebServerApplicationContext)context).getWebServer().getPort();WebView view=new WebView();view.setContextMenuEnabled(false);view.getEngine().setJavaScriptEnabled(true);bridge=new DesktopBridge(stage,context,context.getBean(com.fasterxml.jackson.databind.ObjectMapper.class),context.getBean(com.insulator.common.FileStore.class),context.getBean(com.insulator.image.UploadTicketService.class),context.getEnvironment().getProperty("visual.engine","offline"));
        view.getEngine().getLoadWorker().stateProperty().addListener((observable,previous,current)->{
            if(current==Worker.State.SUCCEEDED&&isAppPage(view.getEngine().getLocation(),port)){
                JSObject window=(JSObject)view.getEngine().executeScript("window");window.setMember("insulatorBridge",bridge);
            }
        });
        view.getEngine().locationProperty().addListener((observable,previous,current)->{
            if(current!=null&&!isAppPage(current,port)){Platform.runLater(()->view.getEngine().load("http://127.0.0.1:"+port+"/app/index.html"));}
        });
        view.getEngine().load("http://127.0.0.1:"+port+"/app/index.html");stage.setTitle("绝缘子巡检图像检测与复核管理系统 V1.0");
        var bounds=Screen.getPrimary().getVisualBounds();
        double width=Math.min(1240,Math.max(900,bounds.getWidth()*.88));
        double height=Math.min(820,Math.max(580,bounds.getHeight()*.88));
        stage.setScene(new Scene(view,width,height));
        stage.setMinWidth(Math.min(960,width));stage.setMinHeight(Math.min(620,height));
        stage.setFullScreen(false);stage.setMaximized(false);
        stage.setX(bounds.getMinX()+(bounds.getWidth()-width)/2);stage.setY(bounds.getMinY()+(bounds.getHeight()-height)/2);
        stage.setOnCloseRequest(event->{context.close();Platform.exit();});stage.show();
    }
    static boolean isAppPage(String value,int expectedPort){try{var uri=java.net.URI.create(value);return "http".equals(uri.getScheme())&&"127.0.0.1".equals(uri.getHost())&&uri.getPort()==expectedPort&&uri.getPath()!=null&&uri.getPath().startsWith("/app/");}catch(Exception error){return false;}}
    @Override public void stop(){if(context!=null&&context.isActive())context.close();}
}
