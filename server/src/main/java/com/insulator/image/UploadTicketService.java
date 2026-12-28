package com.insulator.image;

import com.insulator.common.BizException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

@Component
public class UploadTicketService {
    private record Ticket(long userId, Path file, Instant expiresAt) {}
    private final Map<String,Ticket> tickets=new ConcurrentHashMap<>();
    public String issue(long userId,Path selected) {
        try {
            Path safe=selected.toAbsolutePath().normalize();
            if(!Files.isRegularFile(safe)||Files.size(safe)>20L*1024*1024)throw new BizException(400,"所选图片不存在或超过 20 MB");
            String token=UUID.randomUUID().toString();tickets.put(token,new Ticket(userId,safe,Instant.now().plusSeconds(120)));return token;
        } catch(IOException error){throw new BizException(400,"无法读取用户选择的图片");}
    }
    public String issueUnclaimed(Path selected) {
        try {
            Path safe=selected.toAbsolutePath().normalize();
            if(!Files.isRegularFile(safe)||Files.size(safe)>20L*1024*1024)throw new BizException(400,"所选图片不存在或超过 20 MB");
            String token=UUID.randomUUID().toString();tickets.put(token,new Ticket(0,safe,Instant.now().plusSeconds(120)));return token;
        } catch(IOException error){throw new BizException(400,"无法读取用户选择的图片");}
    }
    public void claim(long userId,String token) {
        Ticket ticket=tickets.get(token);
        if(ticket==null||ticket.userId()!=0||ticket.expiresAt().isBefore(Instant.now()))throw new BizException(400,"选图票据已失效，请重新选择图片");
        tickets.replace(token,ticket,new Ticket(userId,ticket.file(),ticket.expiresAt()));
    }
    public Path consume(long userId,String token) {
        Ticket ticket=tickets.remove(token);
        if(ticket==null||ticket.userId()!=userId||ticket.expiresAt().isBefore(Instant.now()))throw new BizException(400,"选图票据已失效，请重新选择图片");
        try{Path file=ticket.file().toRealPath();if(!Files.isRegularFile(file)||Files.size(file)>20L*1024*1024)throw new BizException(400,"选中的图片文件已失效");return file;}
        catch(IOException error){throw new BizException(400,"选中的图片文件已失效");}
    }
}
