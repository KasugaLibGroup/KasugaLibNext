package cn.kycraft.lattice.testkit;

/** Runtime annotation fixture for validating manifest-to-declaration identity checks. */
@LatticeTest(id = "runner-discovery-sample", tags = {"second", "first"},
        backends = {ExecutionEnvironment.HEADLESS_CLIENT, ExecutionEnvironment.WINDOWED_CLIENT},
        requires = {TestCapability.SERVER_READ})
final class TestRunnerDiscoverySample extends LatticeTestCase {
    @Override
    protected void execute(TestContext context) {
    }
}
