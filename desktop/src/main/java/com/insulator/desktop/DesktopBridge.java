package com.insulator.desktop;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.insulator.common.FileStore;
import com.insulator.image.UploadTicketService;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.concurrent.Worker;
import javafx.scene.input.Clipboard;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import netscape.javascript.JSException;
import netscape.javascript.JSObject;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ConfigurableApplicationContext;
import org.w3c.dom.Document;

public class DesktopBridge {
    private final Stage stage;private final ConfigurableApplicationContext context;private final ObjectMapper json;
    private final Path dataRoot;private final String engine;private final UploadTicketService tickets;
    private boolean pickingImages;
    public DesktopBridge(Stage stage,ConfigurableApplicationContext context,ObjectMapper json,FileStore fileStore,
            UploadTicketService tickets,@Value("${visual.engine:offline}")String engine){
        this.stage=stage;this.context=context;this.json=json;this.dataRoot=fileStore.root();this.tickets=tickets;this.engine=engine;
    }
    public String saveFile(String suggestedName,String base64Content){
        try{FileChooser chooser=new FileChooser();chooser.setTitle("保存查询结果");chooser.setInitialFileName(sanitize(suggestedName));chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV 文件","*.csv"));java.io.File selected=chooser.showSaveDialog(stage);if(selected==null)return "";byte[] bytes=Base64.getDecoder().decode(base64Content);Files.write(selected.toPath(),bytes);return selected.getAbsolutePath();}
        catch(Exception error){return "";}
    }
    public String openDataDir(){try{Files.createDirectories(dataRoot);if(java.awt.Desktop.isDesktopSupported())java.awt.Desktop.getDesktop().open(dataRoot.toFile());}catch(Exception ignored){}return dataRoot.toString();}
    public String appInfo(){return write(Map.of("version","1.0.0","dataRoot",dataRoot.toString(),"engine",engine));}
    private List<File> selectImages() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("选择现场巡检图片");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JPG 和 PNG", "*.jpg", "*.jpeg", "*.png"));
        return chooser.showOpenMultipleDialog(stage);
    }

    private String imageTickets(List<File> selected) throws IOException {
        if (selected == null || selected.isEmpty()) return "[]";
        List<Map<String, Object>> result = new ArrayList<>();
        for (File file : selected) {
            String token = tickets.issueUnclaimed(file.toPath());
            result.add(Map.of("name", file.getName(), "size", file.length(), "token", token));
        }
        return json.writeValueAsString(result);
    }

    public String chooseImages() {
        if (pickingImages) return "[]";
        try { return imageTickets(selectImages()); }
        catch (Exception error) { return "[]"; }
    }

    public boolean chooseImagesAsync() {
        return requestImages(this::selectImages);
    }

    public boolean pasteImagesAsync() {
        return requestImages(() -> {
            Clipboard clipboard = Clipboard.getSystemClipboard();
            if (!clipboard.hasFiles()) return List.of();
            return clipboard.getFiles().stream().filter(file -> {
                String name = file.getName().toLowerCase(Locale.ROOT);
                return (name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".png"))
                        && file.isFile() && file.canRead() && file.length() <= 20L * 1024 * 1024;
            }).distinct().toList();
        });
    }

    private boolean requestImages(Supplier<List<File>> selection) {
        if (!Platform.isFxApplicationThread() || pickingImages || !stage.isShowing()
                || !(stage.getScene().getRoot() instanceof WebView view)
                || !(context instanceof WebServerApplicationContext server)) return false;
        WebEngine web = view.getEngine();
        String location = web.getLocation();
        Document document = web.getDocument();
        if (document == null || web.getLoadWorker().getState() != Worker.State.SUCCEEDED
                || !DesktopLauncher.isAppPage(location, server.getWebServer().getPort())) return false;
        pickingImages = true;
        // Leave the WebKit event handler before opening the native modal dialog.
        Platform.runLater(() -> finishImageSelection(web, document, location, selection));
        return true;
    }

    private boolean samePage(WebEngine web, Document document, String location) {
        Document current = web.getDocument();
        return stage.isShowing() && current != null && location.equals(web.getLocation())
                && web.getLoadWorker().getState() == Worker.State.SUCCEEDED && document.isSameNode(current);
    }

    private void finishImageSelection(WebEngine web, Document document, String location, Supplier<List<File>> source) {
        try {
            if (!samePage(web, document, location)) return;
            String selection = "[]";
            String problem = "";
            try {
                List<File> selected = source.get();
                if (!samePage(web, document, location)) return;
                selection = imageTickets(selected);
            } catch (Exception error) {
                problem = "无法读取所选图片，请确认文件可访问且每张不超过 20 MB。";
            }
            if (samePage(web, document, location)) {
                JSObject window = (JSObject) web.executeScript("window");
                window.call("insulatorImagesSelected", selection, problem);
            }
        } catch (JSException detachedPage) {
            // WebKit may have discarded the page during navigation or shutdown.
        } finally {
            pickingImages = false;
        }
    }
    public String closeApp(){Platform.runLater(()->{context.close();Platform.exit();});return "";}
    private String write(Object value){try{return json.writeValueAsString(value);}catch(IOException error){return "{}";}}
    private static String sanitize(String input){String name=input==null?"export.csv":input.replaceAll("[\\/:*?\"<>|\\p{Cntrl}]","_").trim();if(name.isBlank()||name.equals(".")||name.equals(".."))return "export.csv";return name.length()>120?name.substring(0,120):name;}
}
