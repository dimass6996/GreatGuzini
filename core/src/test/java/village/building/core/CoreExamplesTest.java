package village.building.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CoreExamplesTest {
    @Test void allDemoPlansValidate() {
        var standards=BuildingStandard.load();
        for(var e:CoreExamples.all(standards)) {
            var result=new CoreValidator(standards,e.ground()).inspect(e.plan(),true);
            assertTrue(result.valid(),()->e.name()+": "+result.issues());
        }
    }
}
