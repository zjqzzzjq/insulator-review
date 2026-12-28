package com.insulator.image;

import com.insulator.common.BizException;
import com.insulator.common.Constants;
import com.insulator.common.FileStore;
import com.insulator.common.JdbcIds;
import com.insulator.common.Result;
import com.insulator.common.Rows;
import com.insulator.security.SessionUser;
import com.insulator.security.RequireRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.imageio.ImageIO;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController @RequestMapping("/api")
public class ImageController {
    private final JdbcTemplate jdbc; private final FileStore files; private final TransactionTemplate tx;
    private final UploadTicketService tickets;
    public ImageController(JdbcTemplate jdbc, FileStore files, PlatformTransactionManager manager,UploadTicketService tickets) {
        this.jdbc=jdbc;this.files=files;this.tx=new TransactionTemplate(manager);this.tickets=tickets;
    }
    @PostMapping("/upload") @RequireRole({"ADMIN","INSPECTOR"})
    public Result<List<Map<String,Object>>> upload(@RequestParam long taskId,@RequestParam(required=false) String weatherCode,
            @RequestParam("files") List<MultipartFile> uploads) {
        String weather=weatherCode==null||weatherCode.isBlank()?"UNKNOWN":weatherCode.toUpperCase(Locale.ROOT);
        if(!java.util.Set.of("CLEAR","CLOUDY","FOG","RAIN","SNOW","UNKNOWN").contains(weather))throw new BizException(400,"Unsupported weather code");
        var results=new ArrayList<Map<String,Object>>();
        for(MultipartFile file:uploads) {
            String name=file.getOriginalFilename()==null?"图片":java.nio.file.Path.of(file.getOriginalFilename()).getFileName().toString();
            try { results.add(Map.of("fileName",name,"ok",true,"imageId",saveOne(taskId,weather,name,file.getBytes()))); }
            catch(IOException ignored){results.add(Map.of("fileName",name,"ok",false,"error","无法读取上传文件"));}
            catch (DuplicateImage ignored) { results.add(Map.of("fileName",name,"ok",false,"error","重复图片：该任务已上传过相同文件")); }
            catch (BizException error) { results.add(Map.of("fileName",name,"ok",false,"error",error.getMessage())); }
            catch (Exception error) { results.add(Map.of("fileName",name,"ok",false,"error","图片保存失败，请检查文件或磁盘空间")); }
        }
        return Result.ok(results);
    }
    public record TicketUpload(long taskId,List<String> tickets,String weatherCode){}
    public record Claim(List<String> tickets){}
    @PostMapping("/upload/claim") @RequireRole({"ADMIN","INSPECTOR"})
    public Result<Void> claim(@org.springframework.web.bind.annotation.RequestBody Claim request,HttpServletRequest http){
        SessionUser user=(SessionUser)http.getSession(false).getAttribute(Constants.LOGIN_USER);
        if(request.tickets()==null||request.tickets().isEmpty())throw new BizException(400,"没有待绑定的选图票据");
        request.tickets().forEach(token->tickets.claim(user.userId(),token));return Result.ok();
    }
    @PostMapping("/upload-by-path") @RequireRole({"ADMIN","INSPECTOR"})
    public Result<List<Map<String,Object>>> uploadByPath(@org.springframework.web.bind.annotation.RequestBody TicketUpload request,HttpServletRequest http){
        SessionUser user=(SessionUser)http.getSession(false).getAttribute(Constants.LOGIN_USER);
        String weather=request.weatherCode()==null||request.weatherCode().isBlank()?"UNKNOWN":request.weatherCode().toUpperCase(Locale.ROOT);
        if(!java.util.Set.of("CLEAR","CLOUDY","FOG","RAIN","SNOW","UNKNOWN").contains(weather))throw new BizException(400,"Unsupported weather code");
        var results=new ArrayList<Map<String,Object>>();
        for(String token:request.tickets()){
            try{var path=tickets.consume(user.userId(),token);byte[] data=java.nio.file.Files.readAllBytes(path);results.add(Map.of("fileName",path.getFileName().toString(),"ok",true,"imageId",saveOne(request.taskId(),weather,path.getFileName().toString(),data)));}
            catch(DuplicateImage ignored){results.add(Map.of("fileName","选定图片","ok",false,"error","重复图片：该任务已上传过相同文件"));}
            catch(BizException error){results.add(Map.of("fileName","选定图片","ok",false,"error",error.getMessage()));}
            catch(IOException error){results.add(Map.of("fileName","Selected image","ok",false,"error","Unable to read selected file"));}
        }
        return Result.ok(results);
    }
    private long saveOne(long taskId,String weather,String original,byte[] bytes) {
        if(bytes.length==0)throw new BizException(400,"Empty file");
        if(bytes.length>Constants.MAX_IMAGE_BYTES)throw new BizException(413,"单张图片不能超过 20 MB");
        String ext=org.springframework.util.StringUtils.getFilenameExtension(original);
        if(ext==null||!java.util.Set.of("jpg","jpeg","png").contains(ext.toLowerCase(Locale.ROOT)))throw new BizException(415,"Only JPG/PNG are supported");
        try {
            var image=ImageIO.read(new java.io.ByteArrayInputStream(bytes));
            if(image==null)throw new BizException(400,"Image is corrupt or cannot be decoded");
            int width=image.getWidth(),height=image.getHeight();
            String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            Integer duplicate=jdbc.queryForObject("SELECT COUNT(*) FROM inspection_image WHERE task_id=? AND sha256=?",Integer.class,taskId,hash);
            if(duplicate!=null&&duplicate>0)throw new DuplicateImage();
            String quality=quality(image);
            LocalDateTime captured=exifCapture(bytes);
            return tx.execute(status -> {
                jdbc.queryForObject("SELECT task_id FROM inspection_task WHERE task_id=? FOR UPDATE",Long.class,taskId);
                String state=jdbc.queryForObject("SELECT task_state FROM inspection_task WHERE task_id=?",String.class,taskId);
                if("ARCHIVED".equals(state))throw new BizException(-20009,"任务已归档，只读");
                Integer existing=jdbc.queryForObject("SELECT COUNT(*) FROM inspection_image WHERE task_id=? AND sha256=?",Integer.class,taskId,hash);
                if(existing!=null&&existing>0)throw new DuplicateImage();
                String fileKey=null,thumbKey=null;
                try {
                    fileKey=files.store(bytes,taskId,hash,ext.toLowerCase(Locale.ROOT));
                    thumbKey=files.storeThumbnail(bytes,taskId,hash);
                    long id=JdbcIds.insert(jdbc,"INSERT INTO inspection_image(task_id,file_key,thumb_key,sha256,pixel_width,pixel_height,file_size,captured_at,weather_code,quality_flag,uploaded_at) VALUES(?,?,?,?,?,?,?,?,?,?,SYSTIMESTAMP)","IMAGE_ID",
                            taskId,fileKey,thumbKey,hash,width,height,bytes.length,Timestamp.valueOf(captured),weather,quality);
                    return id;
                } catch(Exception error) {
                    if(fileKey!=null)try{java.nio.file.Files.deleteIfExists(files.resolve(fileKey));}catch(IOException ignored){}
                    if(thumbKey!=null)try{java.nio.file.Files.deleteIfExists(files.resolve(thumbKey));}catch(IOException ignored){}
                    if(error instanceof DuplicateImage duplicateError)throw duplicateError;
                    if(error instanceof RuntimeException runtime)throw runtime;
                    throw new BizException(500,"图片与数据库写入失败");
                }
            });
        }catch(DuplicateImage error){throw error;}
        catch(BizException error){throw error;}
        catch(Exception error){throw new BizException(400,"图片保存失败");}
    }
    private String quality(java.awt.image.BufferedImage image) {
        double sum=0,sum2=0;long count=0;
        for(int y=1;y<image.getHeight()-1;y+=2)for(int x=1;x<image.getWidth()-1;x+=2){double v=gray(image,x,y)*4-gray(image,x-1,y)-gray(image,x+1,y)-gray(image,x,y-1)-gray(image,x,y+1);sum+=v;sum2+=v*v;count++;}
        double variance=count==0?0:sum2/count-(sum/count)*(sum/count);return variance<60?"BLUR":"OK";
    }
    private static double gray(java.awt.image.BufferedImage image,int x,int y){int rgb=image.getRGB(x,y);return .299*((rgb>>>16)&255)+.587*((rgb>>>8)&255)+.114*(rgb&255);}
    private static LocalDateTime exifCapture(byte[] bytes){
        try{var metadata=com.drew.imaging.ImageMetadataReader.readMetadata(new java.io.ByteArrayInputStream(bytes));var directory=metadata.getFirstDirectoryOfType(com.drew.metadata.exif.ExifSubIFDDirectory.class);if(directory!=null){var date=directory.getDateOriginal();if(date!=null)return date.toInstant().atZone(java.time.ZoneId.systemDefault()).toLocalDateTime();}}
        catch(Exception ignored){}return LocalDateTime.now();
    }
    @GetMapping("/image/{id}/origin") public void origin(@PathVariable long id,HttpServletResponse response)throws IOException{serve(id,false,response);}
    @GetMapping("/image/{id}/thumb") public void thumb(@PathVariable long id,HttpServletResponse response)throws IOException{serve(id,true,response);}
    private void serve(long id,boolean thumbnail,HttpServletResponse response)throws IOException{
        var rows=jdbc.query("SELECT file_key,thumb_key FROM inspection_image WHERE image_id=?",(rs,n)->Rows.map(rs),id);
        if(rows.isEmpty()){response.sendError(404);return;}
        String key=String.valueOf(rows.getFirst().get(thumbnail?"thumbKey":"fileKey"));
        try{var path=files.resolve(key);String mime=thumbnail?"image/jpeg":(path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png")?"image/png":"image/jpeg");response.setContentType(mime);response.setHeader("Cache-Control","private, max-age=3600");java.nio.file.Files.copy(path,response.getOutputStream());}
        catch(IOException error){response.sendError(404);}
    }
    private static final class DuplicateImage extends RuntimeException{}
}
