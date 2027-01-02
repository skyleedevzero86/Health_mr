package com.sleekydz86.fhir.web;

import ca.uhn.fhir.context.FhirContext;
import com.sleekydz86.fhir.exception.InvalidFhirSearchException;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.List;

public final class FhirResponses {
    public static final String FHIR_JSON = "application/fhir+json";

    private FhirResponses() {
    }

    public static ResponseEntity<String> of(FhirContext context, IBaseResource resource) {
        if (resource instanceof Bundle bundle) {
            String base = ServletUriComponentsBuilder.fromCurrentContextPath().path("/fhir/").toUriString();
            bundle.getEntry().forEach(entry -> entry.setFullUrl(base + entry.getFullUrl()));
        }
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(FHIR_JSON))
                .body(context.newJsonParser().encodeResourceToString(resource));
    }

    public static Bundle searchset(String type, List<? extends Resource> resources) {
        Bundle bundle = new Bundle().setType(Bundle.BundleType.SEARCHSET).setTotal(resources.size());
        resources.forEach(resource -> bundle.addEntry().setFullUrl(type + "/" + resource.getIdElement().getIdPart()).setResource(resource));
        return bundle;
    }

    public static Long patientNo(String name, String reference) {
        if (reference == null || !reference.matches("Patient/\\d{1,18}")) {
            throw new InvalidFhirSearchException(name + " must use the form Patient/{id}");
        }
        return Long.valueOf(reference.substring("Patient/".length()));
    }
}
