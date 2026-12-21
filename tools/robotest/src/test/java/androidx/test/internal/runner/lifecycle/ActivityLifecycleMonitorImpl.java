package androidx.test.internal.runner.lifecycle;
import androidx.test.runner.lifecycle.*;
import java.util.*;
public final class ActivityLifecycleMonitorImpl implements ActivityLifecycleMonitor {
    private final Map<android.app.Activity, Stage> stages = new IdentityHashMap<>();
    private final List<ActivityLifecycleCallback> cbs = new ArrayList<>();
    public void signalLifecycleChange(Stage s, android.app.Activity a) {
        stages.put(a, s);
        for (ActivityLifecycleCallback c : new ArrayList<>(cbs)) c.onActivityLifecycleChanged(a, s);
    }
    public void addLifecycleCallback(ActivityLifecycleCallback c) { cbs.add(c); }
    public void removeLifecycleCallback(ActivityLifecycleCallback c) { cbs.remove(c); }
    public Stage getLifecycleStageOf(android.app.Activity a) { return stages.get(a); }
    public Collection<android.app.Activity> getActivitiesInStage(Stage s) {
        List<android.app.Activity> out = new ArrayList<>();
        for (Map.Entry<android.app.Activity, Stage> e : stages.entrySet()) if (e.getValue() == s) out.add(e.getKey());
        return out;
    }
}
