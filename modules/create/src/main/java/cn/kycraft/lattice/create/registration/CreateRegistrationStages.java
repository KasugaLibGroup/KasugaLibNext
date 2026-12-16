package cn.kycraft.lattice.create.registration;

import cn.kycraft.lattice.registration.stages.RegistrationStage;

public final class CreateRegistrationStages {
    public static final RegistrationStage<CreateRegistrationEvent> PREPARE = new RegistrationStage<>();

    private CreateRegistrationStages() {
    }
}
