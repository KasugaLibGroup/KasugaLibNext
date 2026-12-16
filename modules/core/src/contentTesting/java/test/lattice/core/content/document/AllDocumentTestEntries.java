package test.lattice.core.content.document;

import io.micronaut.context.annotation.Context;
import cn.kycraft.lattice.registration.lattice.document.DocumentComponentReg;
import cn.kycraft.lattice.registration.lattice.document.DocumentComponentRendererReg;
import cn.kycraft.lattice.registration.lattice.document.DocumentComponentTypes;
import cn.kycraft.lattice.registration.minecraft.item.ItemReg;
import test.lattice.core.CoreTestApplication;

@Context()
public class AllDocumentTestEntries {
    public static ItemReg<TestDocumentItem> testDocumentItem =
            ItemReg.of("test_document_item", TestDocumentItem::new)
                    .setParent(CoreTestApplication.registry);

    public static DocumentComponentReg<DocumentComponentTypes.DocumentString>
            testText = new DocumentComponentReg<>("test_text", DocumentComponentTypes.DocumentString::new)
            .setParent(CoreTestApplication.registry);

    public static DocumentComponentRendererReg<String>
            testTextRenderer = new DocumentComponentRendererReg<>(()-> TestDocument.CR::new)
            .withComponent(testText)
            .setParent(CoreTestApplication.registry);
}
