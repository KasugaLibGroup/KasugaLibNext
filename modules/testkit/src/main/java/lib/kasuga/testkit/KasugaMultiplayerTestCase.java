package lib.kasuga.testkit;

/** Independent topology lifecycle; no legacy facade or Minecraft object is injected. */
public abstract class KasugaMultiplayerTestCase {
    protected void prepare(ParticipantContext context) throws Exception {}
    protected abstract void execute(ParticipantContext context) throws Exception;
    protected void cleanup(ParticipantContext context) throws Exception {}
    public final void runPrepare(ParticipantContext context)throws Exception{prepare(context);}
    public final void runExecute(ParticipantContext context)throws Exception{execute(context);}
    public final void runCleanup(ParticipantContext context)throws Exception{cleanup(context);}
}
