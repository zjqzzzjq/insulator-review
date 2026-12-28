package verify;

import com.insulator.detect.*;
import com.insulator.proc.*;
import com.insulator.visual.*;
import com.insulator.common.BizException;
import com.fasterxml.jackson.databind.*;
import javax.sql.DataSource;
import java.nio.file.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.*;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.datasource.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.*;
import org.springframework.core.io.ClassPathResource;
import org.apache.ibatis.session.SqlSessionFactory;
import static org.junit.jupiter.api.Assertions.*;

@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="INSULATOR_TEST_URL", matches=".+")
class DatabaseTest {
    @org.junit.jupiter.api.io.TempDir Path root;
    @Configuration @EnableTransactionManagement @MapperScan("com.insulator.detect.mapper")
    @Import({RunService.class,ProcDaoImpl.class,DetectionImport.class,DetectController.class})
    static class Config {
        @Bean ObjectMapper json() {return new ObjectMapper();}
        @Bean OfflineJsonEngine offline(ObjectMapper json) {return new OfflineJsonEngine(Path.of("."),json);}
        @Bean DataSource ds() throws Exception {
            return new DriverManagerDataSource(System.getenv("INSULATOR_TEST_URL"),
                    System.getenv("INSULATOR_TEST_USER"), System.getenv("INSULATOR_TEST_PASSWORD"));
        }
        @Bean DataSourceTransactionManager transactionManager(DataSource ds){return new DataSourceTransactionManager(ds);}
        @Bean JdbcTemplate jdbc(DataSource ds){return new JdbcTemplate(ds);}
        @Bean SqlSessionFactory sqlSessionFactory(DataSource ds) throws Exception {
            var b=new SqlSessionFactoryBean();
            b.setDataSource(ds);
            b.setMapperLocations(new ClassPathResource("mapper/detect/DetectMapper.xml"));
            var cfg=new org.apache.ibatis.session.Configuration();
            cfg.setMapUnderscoreToCamelCase(true);
            b.setConfiguration(cfg);
            return b.getObject();
        }
    }
    @Test void concurrentStartsShareOneRun() throws Exception {
        try (var context=new AnnotationConfigApplicationContext(Config.class)) {
            var jdbc=context.getBean(JdbcTemplate.class);
            var tx=new org.springframework.transaction.support.TransactionTemplate(context.getBean(DataSourceTransactionManager.class));
            var runs=context.getBean(RunService.class);
            String tag=java.util.UUID.randomUUID().toString().replace("-","");
            record Fixture(long image,long model) {}
            Fixture fixture=tx.execute(status -> {
                jdbc.update("insert into app_user(username,password_hash,display_name,role_code) values(?,'x','t','INSPECTOR')",tag);
                jdbc.update("insert into power_line(line_code,line_name,voltage_level) values(?,'t','110')",tag);
                jdbc.update("insert into inspection_task(task_code,line_id,owner_id,planned_date,task_state) "+
                        "select ?,l.line_id,u.user_id,sysdate,'OPEN' from power_line l,app_user u where l.line_code=? and u.username=?",tag,tag,tag);
                jdbc.update("insert into inspection_image(task_id,file_key,sha256,pixel_width,pixel_height,file_size,captured_at) "+
                        "select task_id,?,rpad('1',64,'1'),640,480,10,localtimestamp from inspection_task where task_code=?",tag,tag);
                jdbc.update("insert into model_version(model_code,model_version,input_size,weight_sha256,is_active) values(?,'t',1280,rpad('0',64,'0'),'N')",tag);
                return new Fixture(jdbc.queryForObject("select image_id from inspection_image where file_key=?",Long.class,tag),
                        jdbc.queryForObject("select model_id from model_version where model_code=?",Long.class,tag));
            });
            try (var clients=java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
                var ready=new java.util.concurrent.CyclicBarrier(2);
                java.util.concurrent.Callable<Long> start=()-> {
                    ready.await(10,java.util.concurrent.TimeUnit.SECONDS);
                    return runs.startRun(fixture.image(),fixture.model(),.25).runId();
                };
                var first=clients.submit(start);
                var second=clients.submit(start);
                assertEquals(first.get(30,java.util.concurrent.TimeUnit.SECONDS),second.get(30,java.util.concurrent.TimeUnit.SECONDS));
                assertEquals(1,jdbc.queryForObject("select count(*) from detection_run where image_id=?",Integer.class,fixture.image()));
            } finally {
                tx.executeWithoutResult(status -> {
                    jdbc.update("delete from detection_run where image_id=?",fixture.image());
                    jdbc.update("delete from inspection_image where image_id=?",fixture.image());
                    jdbc.update("delete from inspection_task where task_code=?",tag);
                    jdbc.update("delete from model_version where model_id=?",fixture.model());
                    jdbc.update("delete from power_line where line_code=?",tag);
                    jdbc.update("delete from app_user where username=?",tag);
                });
            }
        }
    }

    @Test void actualMapperAndTransaction() throws Exception {
        try (var context=new AnnotationConfigApplicationContext(Config.class)) {
            var jdbc=context.getBean(JdbcTemplate.class);
            var tx=new org.springframework.transaction.support.TransactionTemplate(context.getBean(DataSourceTransactionManager.class));
            tx.executeWithoutResult(status -> {
                status.setRollbackOnly();
                assertEquals(0,jdbc.queryForObject("select count(*) from detection_run where run_state in ('PENDING','RUNNING')",Integer.class),"use a dedicated idle test schema");
                String tag=java.util.UUID.randomUUID().toString().replace("-","");
                jdbc.update("insert into app_user(username,password_hash,display_name,role_code) values(?,'x','t','REVIEWER')",tag);
                long user=jdbc.queryForObject("select user_id from app_user where username=?",Long.class,tag);
                jdbc.update("insert into power_line(line_code,line_name,voltage_level) values(?,'t','110')",tag);
                long line=jdbc.queryForObject("select line_id from power_line where line_code=?",Long.class,tag);
                jdbc.update("insert into inspection_task(task_code,line_id,owner_id,planned_date,task_state) values(?,?,?,sysdate,'OPEN')",tag,line,user);
                long task=jdbc.queryForObject("select task_id from inspection_task where task_code=?",Long.class,tag);
                jdbc.update("update model_version set is_active='N' where is_active='Y'");
                jdbc.update("insert into model_version(model_code,model_version,input_size,weight_sha256,is_active) values(?,'t',1280,rpad('0',64,'0'),'Y')",tag);
                for(int i=1;i<=2;i++) jdbc.update("insert into inspection_image(task_id,file_key,sha256,pixel_width,pixel_height,file_size,captured_at) values(?,?,?,640,480,10,localtimestamp)",task,tag+i,(""+i).repeat(64));
                var runs=context.getBean(RunService.class);
                var proc=context.getBean(ProcDao.class);
                var api=context.getBean(DetectController.class);
                assertEquals(2,runs.statusByTask(task).items().size());
                var start=new DetectController.Start(null,task);
                var result=(RunService.Items<?>)api.start(start).data();
                assertEquals(2,result.items().size());
                assertEquals(result,api.start(start).data());
                var j=runs.claimOne();
                assertEquals("OFFLINE_IMPORT",j.resultSource());
                assertEquals("RUNNING",runs.statusByRun(j.runId()).runState());
                proc.finishRun(j.runId(),"[]");
                var review=proc.submitReview(j.runId(),user,"ABSENT","[]",null);
                assertTrue(review>0);
                var second=runs.claimOne();
                runs.fail(second.runId(),false,"temporary");
                second=runs.claimOne();
                assertEquals(1,jdbc.queryForObject("select retry_cnt from detection_run where run_id=?",Integer.class,second.runId()));
                String boxes="[{\"classCode\":\"STRING\",\"score\":0.8,\"x1\":1,\"y1\":2,\"x2\":9,\"y2\":10}]";
                proc.finishRun(second.runId(),boxes);
                long box=runs.statusByRun(second.runId()).boxes().getFirst().boxId();
                proc.submitReview(second.runId(),user,"PRESENT","[{\"boxId\":"+box+",\"decision\":\"KEEP\"}]",null);
                assertEquals("Y",proc.isArchivable(task));
                var imp=new DetectController.Import(j.imageId(),"[]");
                var fresh=(RunService.Brief)api.importBoxes(imp).data();
                assertEquals("SUCCESS",fresh.runState());
                assertTrue(proc.isArchivable(task).startsWith("N:"));
                var error=assertThrows(BizException.class,()->proc.submitReview(j.runId(),user,"ABSENT","[]",null));
                assertEquals(-20003,error.code);
                assertEquals(2,runs.statusByTask(task).items().size());
                assertEquals(3,jdbc.queryForObject("select count(*) from detection_run r join inspection_image i on i.image_id=r.image_id where i.task_id=?",Integer.class,task));

                var json=context.getBean(ObjectMapper.class);
                Path image=root.resolve(j.fileKey());
                Path model=root.resolve("unregistered.onnx");
                Path offlineFile=root.resolve(j.imageId()+".json");
                try (var detector=new OnnxYoloDetector(model,false)) {
                    Files.createFile(image);
                    Files.writeString(model,"different weight bytes");
                    var scheduler=new DetectionScheduler(runs,proc,new OfflineJsonEngine(root,json),
                            detector,json,root.toString(),.45);
                    long failed=runs.startImage(j.imageId()).runId();
                    for (int attempt=0;attempt<4;attempt++) scheduler.poll();
                    assertEquals("FAILED",runs.statusByRun(failed).runState());
                    assertEquals(3,jdbc.queryForObject("select retry_cnt from detection_run where run_id=?",Integer.class,failed));
                    Files.writeString(offlineFile,boxes);
                    long valid=runs.startImage(j.imageId()).runId();
                    scheduler.poll();
                    assertEquals(1,runs.statusByRun(valid).boxes().size());
                    Files.writeString(offlineFile,"[]");
                    long empty=runs.startImage(j.imageId()).runId();
                    scheduler.poll();
                    assertEquals("SUCCESS",runs.statusByRun(empty).runState());
                    assertTrue(runs.statusByRun(empty).boxes().isEmpty());
                    assertEquals(1,runs.statusByRun(valid).boxes().size());

                    long different=runs.startImage(j.imageId()).runId();
                    jdbc.update("update detection_run set result_source='ONLINE' where run_id=?",different);
                    scheduler.poll();
                    assertEquals("FAILED",runs.statusByRun(different).runState());
                    assertEquals("MODEL_HASH_MISMATCH",runs.statusByRun(different).errorMsg());
                    long timedOut=runs.startImage(j.imageId()).runId();
                    assertEquals(timedOut,runs.claimOne().runId());
                    jdbc.update("update detection_run set started_at=localtimestamp-interval '11' minute where run_id=?",timedOut);
                    runs.expireTimedOutRuns();
                    assertEquals("TIMEOUT",runs.statusByRun(timedOut).errorMsg());
                    assertThrows(BizException.class,()->proc.finishRun(timedOut,"[]"));
                    runs.fail(timedOut,false,"late worker");
                    assertEquals("FAILED",runs.statusByRun(timedOut).runState());
                } catch (Exception ex) {
                    throw new AssertionError(ex);
                }
            });
        }
    }
}

