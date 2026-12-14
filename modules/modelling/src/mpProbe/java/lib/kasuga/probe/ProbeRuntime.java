package lib.kasuga.probe;

import com.google.gson.Gson;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ProbeRuntime {
    public static final String ROLE = System.getProperty("kasuga.mpProbe.role", "");
    public static final String RUN = System.getProperty("kasuga.mpProbe.runId", "");
    private static final Gson JSON = new Gson();
    private static final AtomicBoolean BOOT = new AtomicBoolean(), ENDED = new AtomicBoolean();
    public static volatile boolean closing, armed;
    public static volatile long ticks, lastTick = System.nanoTime();
    public static volatile long readyAt;
    private static long bootAt;
    private ProbeRuntime() {}
    public static void boot() {
        if (!BOOT.compareAndSet(false, true)) return;
        bootAt = System.nanoTime();
        emit("BOOT", Map.of("pid", ProcessHandle.current().pid()));
        var timer = Executors.newSingleThreadScheduledExecutor(r -> { var t = new Thread(r,"mp-probe-watchdog"); t.setDaemon(true); return t; });
        timer.scheduleAtFixedRate(() -> {
            if (closing) return;
            if (System.nanoTime() - bootAt > TimeUnit.SECONDS.toNanos(360)) fail("host_wall_timeout", ROLE);
            if (readyAt != 0 && System.nanoTime() - lastTick > TimeUnit.SECONDS.toNanos(3)) fail("target_tick_stalled", ROLE);
            emit("PULSE", Map.of("tick",ticks));
            if (ROLE.equals("server:0")) ProbeServer.monitor();
            else ProbeClient.monitor();
        },250,250,TimeUnit.MILLISECONDS);
        // DedicatedServer owns System.in. Its probe command delegates to control() below.
        if(ROLE.equals("server:0")) return;
        var input = new Thread(() -> {
            try (var reader = new BufferedReader(new InputStreamReader(System.in))) {
                String line;
                while ((line=reader.readLine()) != null) {
                    control(line);
                }
            } catch(Exception e) { fail("control_input_failed",ROLE); }
        },"mp-probe-parent-control");
        input.setDaemon(true); input.start();
    }
    public static void control(String line){
        if(line.equals("ARM"))armed=true;
        else if(line.equals("PREPARE_STOP"))closing=true;
        else if(line.equals("STOP")||line.equals("STOP_FAIL")){
            closing=true;boolean failed=line.equals("STOP_FAIL");emit("STOPPED",Map.of("expectedFailure",failed));
            var exit=new Thread(()->System.exit(failed?2:0),"mp-probe-exit");exit.setDaemon(true);exit.start();
        }else if(line.startsWith("ABORT ")){
            var abort=new Thread(()->fail("parent_observed_process_exit",line.substring(6)),"mp-probe-abort");abort.setDaemon(true);abort.start();
        }
    }
    public static void tick() { ticks++; lastTick=System.nanoTime(); }
    public static void ready(Map<String,Object> details) {
        if(readyAt!=0) return;
        readyAt=System.nanoTime(); emit("READY",details);
    }
    public static synchronized void emit(String type, Map<String,?> values) {
        Map<String,Object> event=new LinkedHashMap<>();
        event.put("event",type); event.put("role",ROLE); event.put("runId",RUN); event.put("hostNano",System.nanoTime());
        event.putAll(values);
        System.out.println("MP_PROBE " + JSON.toJson(event)); System.out.flush();
    }
    public static void fail(String reason, String missing) {
        if(closing || !ENDED.compareAndSet(false,true)) return;
        closing=true;
        emit("FAIL",Map.of("reason",reason,"missingParticipant",missing));
        System.exit(2);
    }
}
