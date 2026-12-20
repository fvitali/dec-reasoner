PREFIX : <http://example.org/bench/>
PREFIX dec: <http://w3id.org/conjectures/>
PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
PREFIX owl: <http://www.w3.org/2002/07/owl#>

# Change the schema: the range of wrote becomes Work instead of Book, and Writer becomes a sub-class of Painter.
DELETE DATA { :wrote rdfs:range :Book } ;
INSERT DATA { :wrote rdfs:range :Work . :Writer rdfs:subClassOf :Painter }
