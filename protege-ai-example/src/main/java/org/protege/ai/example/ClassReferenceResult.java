package org.protege.ai.example;

import org.semanticweb.owlapi.model.OWLClass;

/** Retains the typed class for Protégé; model output contains its tagged structural OWL JSON. */
public record ClassReferenceResult(OWLClass owlClass) {}
