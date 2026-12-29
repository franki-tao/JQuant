package jquant.cli;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import jquant.china.CgbFutures;
import jquant.china.CnySwapCurve;
import jquant.portfolio.MarketDataSnapshot;
import jquant.service.api.bond.dto.FixedRateBondRequest;
import jquant.service.api.china.ChinaController;
import jquant.service.api.curve.dto.OisBootstrapRequest;
import jquant.service.api.portfolio.PortfolioRequest;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Inline JSON Schema for the acyclic request records. Business rules stay in the pricing services. */
final class InputSchema {
    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    private InputSchema() {}

    static ObjectNode of(Type type) {
        ObjectNode node = JSON.objectNode();
        if (type instanceof ParameterizedType p) {
            if (p.getRawType() == List.class)
                return node.put("type", "array").set("items", of(p.getActualTypeArguments()[0]));
            if (p.getRawType() == Map.class)
                return node.put("type", "object").set("additionalProperties", of(p.getActualTypeArguments()[1]));
        }
        Class<?> cls = (Class<?>) type;
        if (cls == LocalDate.class) return node.put("type", "string").put("format", "date");
        if (cls == String.class) return node.put("type", "string");
        if (cls == boolean.class || cls == Boolean.class) return node.put("type", "boolean");
        if (cls == int.class || cls == Integer.class || cls == long.class || cls == Long.class)
            return node.put("type", "integer");
        if (cls == double.class || cls == Double.class) return node.put("type", "number");
        if (cls.isArray()) return node.put("type", "array").set("items", of(cls.componentType()));
        if (cls.isEnum()) {
            var values = node.put("type", "string").putArray("enum");
            for (var option : cls.getEnumConstants()) values.add(option.toString());
            return node;
        }
        if (cls.isAnnotationPresent(JsonSubTypes.class)) {
            var choices = node.putArray("oneOf");
            String key = cls.getAnnotation(JsonTypeInfo.class).property();
            for (var variant : cls.getAnnotation(JsonSubTypes.class).value()) {
                var choice = of(variant.value());
                choice.withObject("/properties").putObject(key).put("const", variant.name());
                choice.withArray("required").add(key);
                choices.add(choice);
            }
            return node;
        }
        if (!cls.isRecord()) throw new IllegalStateException("Unsupported request type " + cls.getName());
        var properties = node.put("type", "object").put("additionalProperties", false).putObject("properties");
        var required = node.putArray("required");
        for (var field : cls.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) continue;
            ObjectNode value = of(field.getGenericType());
            boolean mandatory = field.getType().isPrimitive() || field.isAnnotationPresent(NotNull.class)
                    || field.isAnnotationPresent(NotBlank.class) || field.isAnnotationPresent(NotEmpty.class)
                    || cls == ChinaController.CurveRequest.class || cls.getEnclosingClass() == CgbFutures.class
                    || cls.getEnclosingClass() == CnySwapCurve.class
                    || (field.getType() == OisBootstrapRequest.class && cls != FixedRateBondRequest.class)
                    || cls.getEnclosingClass() == MarketDataSnapshot.class
                    || (cls == MarketDataSnapshot.class && List.of("evaluationDate", "curves").contains(field.getName()));
            if (field.isAnnotationPresent(Positive.class)) value.put("exclusiveMinimum", 0);
            if (field.isAnnotationPresent(PositiveOrZero.class)) value.put("minimum", 0);
            if (field.isAnnotationPresent(NotEmpty.class) && field.getType() == List.class) value.put("minItems", 1);
            if (field.isAnnotationPresent(NotBlank.class)) value.put("minLength", 1);
            if (field.isAnnotationPresent(Min.class)) value.put("minimum", field.getAnnotation(Min.class).value());
            if (field.isAnnotationPresent(Max.class)) value.put("maximum", field.getAnnotation(Max.class).value());
            var size = field.getAnnotation(Size.class);
            if (size != null) {
                String unit = field.getType() == String.class ? "Length" : "Items";
                if (size.min() > 0) value.put("min" + unit, size.min());
                if (size.max() < Integer.MAX_VALUE) value.put("max" + unit, size.max());
            }
            if (mandatory) required.add(field.getName());
            else {
                ObjectNode nullable = JSON.objectNode();
                nullable.putArray("anyOf").add(value).addObject().put("type", "null");
                value = nullable;
            }
            Schema info = field.getAnnotation(Schema.class);
            if (info != null && !info.description().isBlank()) value.put("description", info.description());
            properties.set(field.getName(), value);
        }
        if (cls == PortfolioRequest.class) {
            var choices = node.putArray("oneOf");
            for (String key : List.of("snapshot", "snapshotId")) {
                var variant = choices.addObject();
                variant.putArray("required").add(key);
                variant.putObject("properties").putObject(key).putObject("not").put("type", "null");
            }
        }
        return node;
    }
}
