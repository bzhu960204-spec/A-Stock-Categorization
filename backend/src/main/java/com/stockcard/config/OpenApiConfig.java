package com.stockcard.config;

import com.stockcard.controller.DocEntryController;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.core.converter.ModelConverterContext;
import io.swagger.v3.core.jackson.ModelResolver;
import io.swagger.v3.core.jackson.TypeNameResolver;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Schema;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springdoc.core.providers.ObjectMapperProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.util.StringUtils;
import tools.jackson.databind.JavaType;

/**
 * OpenAPI description (E4 / F7), served only in the dev profile: springdoc's beans (and so this configuration) only exist when
 * {@code springdoc.api-docs.enabled=true}. The frontend generates TypeScript types from part of it (see
 * {@code OpenApiContractTest}).
 */
@Configuration
@ConditionalOnProperty(name = "springdoc.api-docs.enabled", havingValue = "true")
public class OpenApiConfig {

    @Bean
    public OpenAPI openApi() {
        return new OpenAPI().info(new Info().title("Stock Card API").version("1"));
    }

    /**
     * The resolver springdoc would use, except that nested classes are named after their outer class: several controllers /
     * services declare {@code Card}, {@code Dashboard}, {@code ManualSeriesRequest}..., and with plain simple names
     * one schema silently replaced the other. Registered first, so it ends up last in springdoc's converter chain (a
     * ModelResolver resolves a type without calling the rest of the chain).
     */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public ModelResolver qualifiedNestedNamesModelResolver(ObjectMapperProvider mappers) {
        return new ModelResolver(mappers.jsonMapper(), new NestedTypeNameResolver()).openapi31(mappers.isOpenapi31());
    }

    /**
     * Response models in a {@link NullMarked} class: Jackson writes every property (nulls included), so all of them are
     * required, and only fields declared {@link Nullable} may be {@code null}. In other models (request bodies) a
     * {@link Nullable} field may be {@code null} but stays optional.
     */
    @Bean
    public ModelConverter nullMarkedProperties() {
        return new NullMarkedProperties();
    }

    /**
     * Endpoints inherited from {@link DocEntryController} share method names across Idea and Trade, which springdoc would
     * tell apart with order-dependent suffixes ({@code getAll_1}); name them after the module instead ({@code ideaGetAll},
     * {@code tradeGetAll}).
     */
    @Bean
    public OperationCustomizer docEntryOperationIds() {
        return (operation, handlerMethod) -> {
            if (handlerMethod.getMethod().getDeclaringClass() == DocEntryController.class) {
                String module = handlerMethod.getBeanType().getSimpleName().replaceFirst("Controller$", "");
                String method = handlerMethod.getMethod().getName();
                operation.setOperationId(StringUtils.uncapitalize(module) + StringUtils.capitalize(method));
            }
            return operation;
        };
    }

    static final class NestedTypeNameResolver extends TypeNameResolver {

        @Override
        protected String getNameOfClass(Class<?> cls) {
            String name = super.getNameOfClass(cls);
            Class<?> outer = cls.getEnclosingClass();
            if (outer == null || !cls.getName().startsWith("com.stockcard.")) return name;
            String prefix = outer.getSimpleName().replaceFirst("(Controller|Service)$", "");
            return name.startsWith(prefix) ? name : prefix + name;
        }
    }

    static final class NullMarkedProperties implements ModelConverter {

        @Override
        public Schema<?> resolve(AnnotatedType type, ModelConverterContext context, Iterator<ModelConverter> chain) {
            Schema<?> schema = chain.hasNext() ? chain.next().resolve(type, context, chain) : null;
            Class<?> cls = rawClass(type);
            if (schema == null || cls == null || !isOwnModel(cls)) return schema;
            String ref = schema.get$ref();
            Schema<?> model =
                    ref == null ? schema : context.getDefinedModels().get(ref.substring(ref.lastIndexOf('/') + 1));
            if (model == null || model.getProperties() == null) return schema;
            if (isNullMarked(cls))
                model.setRequired(new ArrayList<>(model.getProperties().keySet()));
            for (Map.Entry<String, Schema> property : model.getProperties().entrySet()) {
                if (isNullable(cls, property.getKey())) property.setValue(nullable(property.getValue()));
            }
            return schema;
        }

        /** OpenAPI 3.1: {@code type: [T, "null"]}, or {@code anyOf: [$ref, null]} for a reference. */
        @SuppressWarnings({"rawtypes", "unchecked"})
        private static Schema nullable(Schema property) {
            if (property.get$ref() != null) {
                return new Schema().anyOf(List.of(property, new Schema().addType("null")));
            }
            if (property.getTypes() != null) property.addType("null");
            return property;
        }

        private static boolean isNullable(Class<?> cls, String property) {
            for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
                try {
                    Field field = c.getDeclaredField(property);
                    return field.getAnnotatedType().isAnnotationPresent(Nullable.class);
                } catch (NoSuchFieldException e) {
                    // declared further up
                }
            }
            return false;
        }

        private static @Nullable Class<?> rawClass(AnnotatedType type) {
            if (type.getType() instanceof Class<?> cls) return cls;
            if (type.getType() instanceof JavaType javaType) return javaType.getRawClass();
            return null;
        }

        /** Only our own models: Spring's packages are @NullMarked too (e.g. SseEmitter). */
        private static boolean isOwnModel(Class<?> cls) {
            return cls.getName().startsWith("com.stockcard.");
        }

        private static boolean isNullMarked(Class<?> cls) {
            for (Class<?> c = cls; c != null; c = c.getEnclosingClass()) {
                if (c.isAnnotationPresent(NullMarked.class)) return true;
            }
            return cls.getPackage() != null && cls.getPackage().isAnnotationPresent(NullMarked.class);
        }
    }
}
