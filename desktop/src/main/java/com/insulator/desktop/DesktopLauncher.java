package com.insulator.desktop;

import com.insulator.InsulatorApplication;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.concurrent.Worker;
import javax.swing.JPasswordField;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JLabel;
import java.awt.GridLayout;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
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
    static void configureVisual(Path data) {
        if (System.getProperty("visual.engine") != null || System.getenv("VISUAL_ENGINE") != null) return;
        Path selection = data.resolve("selected-onnx.txt");
        Path model = data.resolve("model/yolo26n-insulator.onnx");
        if (Files.isRegularFile(selection)) {
            try {
                String path = Files.readString(selection).replace("\uFEFF", "").strip();
                if (!path.isEmpty() && Files.isRegularFile(Path.of(path))) model = Path.of(path);
            } catch (IOException | java.nio.file.InvalidPathException e) {
                System.err.println("无法读取模型选择文件，将按已启用版本查找权重");
            }
        }
        if (Files.isRegularFile(model) || Files.isRegularFile(selection)) {
            System.setProperty("visual.engine", "onnx");
            if (System.getProperty("visual.model-path") == null && System.getenv("VISUAL_MODEL_PATH") == null)
                System.setProperty("visual.model-path", model.toString());
        }
    }

    public static void main(String[] args){
        System.setProperty("java.awt.headless","false");
        configureVisual(Path.of(System.getenv().getOrDefault("APP_FILE_ROOT",
                Path.of(System.getProperty("user.home"), "insulator-data").toString())));
        if(System.getenv("DB_URL")==null&&System.getProperty("DB_URL")==null)
            System.setProperty("spring.datasource.url","jdbc:oracle:thin:@//localhost:1521/orclpdb");
        if(System.getenv("DB_PASSWORD")==null&&System.getProperty("DB_PASSWORD")==null){
            JPasswordField password=new JPasswordField(24);
            JPanel panel=new JPanel(new GridLayout(0,1,0,6));
            panel.add(new JLabel("请输入 Oracle 项目数据库账号 INSULATOR_APP 的密码"));
            panel.add(password);
            int result=JOptionPane.showConfirmDialog(null,panel,"连接项目数据库",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE);
            if(result!=JOptionPane.OK_OPTION)return;
            char[] value=password.getPassword();
            try{System.setProperty("DB_PASSWORD",new String(value));}
            finally{java.util.Arrays.fill(value,'\0');}
        }
        context=new SpringApplicationBuilder(InsulatorApplication.class).headless(false).run(args);
        Application.launch(args);
    }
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
