PREFIX : <http://example.org/bench/>
PREFIX dec: <http://w3id.org/conjectures/>
PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
PREFIX owl: <http://www.w3.org/2002/07/owl#>

# Delete a statement of content of the same deep world (the first one of the world in the file).
DELETE DATA { GRAPH :W47 { :Katia_Jansen :livesIn :Berlin } }
