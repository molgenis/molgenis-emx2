from __future__ import annotations

DEFAULTS = (
    ("afr", "http://purl.allotrope.org/ontologies/result#"),
    ("afrl", "http://purl.allotrope.org/ontologies/role#"),
    ("csvw", "http://www.w3.org/ns/csvw#"),
    ("dc", "http://purl.org/dc/elements/1.1/"),
    ("dcat", "http://www.w3.org/ns/dcat#"),
    ("dcatap", "http://data.europa.eu/r5r/"),
    ("dcterms", "http://purl.org/dc/terms/"),
    ("edam", "http://edamontology.org/"),
    ("efo", "http://www.ebi.ac.uk/efo/"),
    ("ejp", "https://w3id.org/ejp-rd/vocabulary#"),
    ("ensembl", "http://ensembl.org/glossary/"),
    ("fdp-o", "https://w3id.org/fdp/fdp-o#"),
    ("fg", "https://w3id.org/fair-genomes/resource/"),
    ("foaf", "http://xmlns.com/foaf/0.1/"),
    ("healthdcatap", "http://healthdataportal.eu/ns/health#"),
    ("hl7", "http://purl.bioontology.org/ontology/HL7/"),
    ("hri", "https://w3id.org/health-ri/metadata-vocabulary#"),
    ("ldp", "http://www.w3.org/ns/ldp#"),
    ("lnc", "http://purl.bioontology.org/ontology/LNC/"),
    ("mesh", "http://purl.bioontology.org/ontology/MESH/"),
    ("obo", "http://purl.obolibrary.org/obo/"),
    ("oboInOwl", "http://www.geneontology.org/formats/oboInOwl#"),
    ("odrl", "http://www.w3.org/ns/odrl/2/"),
    ("ordo", "http://www.orpha.net/ORDO/"),
    ("org", "http://www.w3.org/ns/org#"),
    ("owl", "http://www.w3.org/2002/07/owl#"),
    ("prov", "http://www.w3.org/ns/prov#"),
    ("qb", "http://purl.org/linked-data/cube#"),
    ("rdf", "http://www.w3.org/1999/02/22-rdf-syntax-ns#"),
    ("rdfs", "http://www.w3.org/2000/01/rdf-schema#"),
    ("schema", "https://schema.org/"),
    ("sio", "http://semanticscience.org/resource/"),
    ("skos", "http://www.w3.org/2004/02/skos/core#"),
    ("snomedct", "http://purl.bioontology.org/ontology/SNOMEDCT/"),
    ("vcard", "http://www.w3.org/2006/vcard/ns#"),
    ("xsd", "http://www.w3.org/2001/XMLSchema#"),
)
OMOP = (
    ("athena", "https://athena.ohdsi.org/search-terms/terms/"),
    ("omopUnit", "https://athena.ohdsi.org/search-terms/terms/"),
    ("omopType", "https://athena.ohdsi.org/search-terms/terms/"),
    ("omopField", "https://ohdsi.github.io/CommonDataModel/cdm54.html#"),
)


def semantic_prefixes():
    """Headerless prefix,iri CSV with no blank line: a custom value replaces the defaults, and a malformed one throws on every read."""
    return "\n".join(f"{prefix},{iri}" for prefix, iri in DEFAULTS + OMOP)
