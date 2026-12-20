PREFIX : <http://example.org/bench/>
PREFIX dec: <http://w3id.org/conjectures/>
PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
PREFIX owl: <http://www.w3.org/2002/07/owl#>

# Delete a citation inside a world: the branch below W28 (W37 and what hangs from it) is no longer reachable.
DELETE DATA { GRAPH :W28 { :W37 :believedBy :Elena_Hartmann } }
