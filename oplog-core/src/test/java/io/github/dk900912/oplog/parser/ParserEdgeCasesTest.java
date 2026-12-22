package io.github.dk900912.oplog.parser;

import io.github.dk900912.oplog.annotation.OperationLog;
import io.github.dk900912.oplog.model.BizCategory;
import io.github.dk900912.oplog.model.OperationLogMetadata;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;

class ParserEdgeCasesTest {

    @Test
    void shouldParseAllRequestMappingVariantsAndNegativeCacheServiceMethods() throws Exception {
        RequestMappingParser parser = new RequestMappingParser();

        assertThat(parser.parse(SampleController.class.getDeclaredMethod("get")))
                .isEqualTo("GET /api/v1/vpcs");
        assertThat(parser.parse(SampleController.class.getDeclaredMethod("post")))
                .isEqualTo("POST /api/v1/vpcs/create");
        assertThat(parser.parse(SampleController.class.getDeclaredMethod("put")))
                .isEqualTo("PUT /api/v1/vpcs/item");
        assertThat(parser.parse(SampleController.class.getDeclaredMethod("delete")))
                .isEqualTo("DELETE /api/v1/vpcs/item");
        assertThat(parser.parse(SampleController.class.getDeclaredMethod("patch")))
                .isEqualTo("PATCH /api/v1/vpcs/patch");
        assertThat(parser.parse(SampleController.class.getDeclaredMethod("valueAlias")))
                .isEqualTo("POST /api/v1/vpcs/alias");
        assertThat(parser.parse(SampleController.class.getDeclaredMethod("multiPath")))
                .isEqualTo("GET /api/v1/vpcs/first");

        // Unannotated helper method on @RequestMapping class must NOT leak class path
        assertThat(parser.parse(SampleController.class.getDeclaredMethod("helper"))).isNull();

        // No class-level mapping & root "/" path
        assertThat(parser.parse(RootController.class.getDeclaredMethod("ping")))
                .isEqualTo("GET /ping");
        assertThat(parser.parse(RootController.class.getDeclaredMethod("rootSlash")))
                .isEqualTo("GET /");

        // Class-level HTTP method inherited when method mapping leaves method() empty
        assertThat(parser.parse(ClassMethodController.class.getDeclaredMethod("submit")))
                .isEqualTo("POST /jobs/submit");

        // Interface method with concrete targetClass (JDK dynamic proxy scenario)
        Method ifaceMethod = ApiInterface.class.getDeclaredMethod("fetch");
        assertThat(parser.parse(ifaceMethod, ApiImpl.class)).isEqualTo("GET /iface/fetch");
        assertThat(parser).isInstanceOf(EndpointResolver.class);
        EndpointResolver resolver = parser;
        assertThat(resolver.resolve(ifaceMethod, ApiImpl.class)).isEqualTo("GET /iface/fetch");

        // Non-controller service method (negative cache hit on second call)
        Method serviceMethod = PlainService.class.getDeclaredMethod("run");
        assertThat(parser.parse(serviceMethod)).isNull();
        assertThat(parser.parse(serviceMethod)).isNull();
        assertThat(resolver.resolve(serviceMethod, PlainService.class)).isNull();
    }

    @Test
    void shouldParseAndCacheOperationLogMetadataIncludingInterfaceImplTargetClass() throws Exception {
        OperationLogMetadataParser parser = new OperationLogMetadataParser();

        Method annotated = PlainService.class.getDeclaredMethod("annotated");
        OperationLogMetadata meta = parser.parse(annotated);
        assertThat(meta).isNotNull();
        assertThat(meta.bizCategory()).isEqualTo(BizCategory.UPDATE);
        assertThat(meta.ignoreFields()).containsExactlyInAnyOrder("f1", "f2");
        assertThat(parser.parse(annotated)).isSameAs(meta);

        // Annotation only on impl class, queried via interface method + targetClass
        Method ifaceMethod = ApiInterface.class.getDeclaredMethod("fetch");
        OperationLogMetadata implMeta = parser.parse(ifaceMethod, ApiImpl.class);
        assertThat(implMeta).isNotNull();
        assertThat(implMeta.bizTarget()).isEqualTo("IFACE_IMPL");

        Method plain = PlainService.class.getDeclaredMethod("run");
        assertThat(parser.parse(plain)).isNull();
        assertThat(parser.parse(plain)).isNull();

        Method customCode = PlainService.class.getDeclaredMethod("customCode");
        OperationLogMetadata customMeta = parser.parse(customCode);
        assertThat(customMeta).isNotNull();
        assertThat(customMeta.bizCategory()).isEqualTo(BizCategory.CUSTOM);
        assertThat(customMeta.bizCategoryCode()).isEqualTo("APPROVE");
    }

    @RequestMapping("api/v1/vpcs/")
    static class SampleController {
        @GetMapping
        public void get() {}

        @PostMapping("/create")
        public void post() {}

        @PutMapping("item/")
        public void put() {}

        @DeleteMapping("/item")
        public void delete() {}

        @PatchMapping("patch")
        public void patch() {}

        @RequestMapping(value = "/alias", method = RequestMethod.POST)
        public void valueAlias() {}

        @GetMapping({"/first", "/second"})
        public void multiPath() {}

        public void helper() {}
    }

    static class RootController {
        @GetMapping("ping")
        public void ping() {}

        @GetMapping("/")
        public void rootSlash() {}
    }

    @RequestMapping(path = "/jobs", method = RequestMethod.POST)
    static class ClassMethodController {
        @RequestMapping("/submit")
        public void submit() {}
    }

    interface ApiInterface {
        void fetch();
    }

    @RequestMapping("/iface")
    static class ApiImpl implements ApiInterface {
        @Override
        @GetMapping("/fetch")
        @OperationLog(bizCategory = BizCategory.FIND, bizTarget = "IFACE_IMPL", bizNo = "'1'")
        public void fetch() {}
    }

    static class PlainService {
        public void run() {}

        @OperationLog(
                bizCategory = BizCategory.UPDATE,
                bizTarget = "VPC",
                bizNo = "#id",
                before = "@repo.find(#id)",
                after = "#result",
                ignoreFields = {"f1", "f2"}
        )
        public void annotated() {}

        @OperationLog(
                bizCategoryCode = "APPROVE",
                bizTarget = "ORDER",
                bizNo = "#id"
        )
        public void customCode() {}
    }
}
