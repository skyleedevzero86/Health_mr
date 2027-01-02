package com.sleekydz86.core.audit.aspect;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sleekydz86.core.common.exception.custom.BaseException;
import com.sleekydz86.core.security.masking.util.PersonalDataMasker;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

final class AuditSnapshot {

    private static final PersonalDataMasker MASKER = new PersonalDataMasker();
    private static final Set<String> KEPT = Set.of(
            "paymentStatus", "paymentMethod", "paymentDate", "approvalDate", "approvalNumber", "cardCompany", "coverageKind",
            "prescriptionStatus", "prescriptionType", "prescriptionDate", "treatmentType", "treatmentStatus", "treatmentDate",
            "treatmentStartTime", "treatmentEndTime", "checkInStatus", "checkInDate", "reservationStatus", "reservationYn",
            "reservationDate", "reservationChangeDate", "contractStatus", "contractName", "contractRelationship",
            "medicalTypeCode", "medicalTypeName", "medicalTypeDescription", "departmentName", "certificateNumber",
            "diagnosisDate", "issuedAt", "status", "statusCode", "createdDate", "lastModifiedDate",
            "drugCode", "drugCodes", "drugName", "drugCodeA", "drugCodeB", "unverifiedDrugCodes", "dosage", "dose", "unit",
            "itemSeq", "itemName", "entpName", "mappingFile", "contraindicationFile");

    private final ObjectMapper objectMapper;
    private final Set<String> omitted = new TreeSet<>();

    private AuditSnapshot(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    static JsonNode of(ObjectMapper objectMapper, String name, Object value) {
        if (value == null) {
            return null;
        }
        AuditSnapshot snapshot = new AuditSnapshot(objectMapper);
        JsonNode kept = snapshot.keep(name, objectMapper.valueToTree(value));
        if (snapshot.omitted.isEmpty()) {
            return kept;
        }
        ObjectNode root = kept instanceof ObjectNode object ? object : objectMapper.createObjectNode();
        if (root != kept && kept != null) {
            root.set("value", kept);
        }
        root.set("omitted", objectMapper.valueToTree(snapshot.omitted));
        return root;
    }

    static String failure(Throwable failure) {
        return failure instanceof BaseException expected && expected.getMessage() != null
                ? MASKER.mask(expected.getMessage()) : failure.getClass().getSimpleName();
    }

    private JsonNode keep(String name, JsonNode node) {
        if (node.isObject()) {
            ObjectNode kept = objectMapper.createObjectNode();
            for (Map.Entry<String, JsonNode> field : node.properties()) {
                JsonNode value = keep(field.getKey(), field.getValue());
                if (value != null) {
                    kept.set(field.getKey(), value);
                }
            }
            return kept;
        }
        if (node.isArray()) {
            ArrayNode kept = objectMapper.createArrayNode();
            for (JsonNode element : node) {
                if (element.isValueNode() && !KEPT.contains(name)) {
                    omitted.add(name);
                    return null;
                }
                JsonNode value = keep(name, element);
                if (value != null) {
                    kept.add(value);
                }
            }
            return kept;
        }
        if (node.isNull() || node.isNumber() || node.isBoolean() || KEPT.contains(name)) {
            return node;
        }
        omitted.add(name);
        return null;
    }
}
