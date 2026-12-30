-- Decision of each site in its local approval. Before, a site counted as approved as soon as it had a local approval
-- document, so these sites stay approved.
ALTER TABLE samply.project_bridgehead ADD COLUMN local_approval_state TEXT NOT NULL DEFAULT 'CREATED';

UPDATE samply.project_bridgehead pb SET local_approval_state = 'ACCEPTED'
WHERE EXISTS (SELECT 1 FROM samply.project_document pd
              WHERE pd.project_id = pb.project_id AND pd.bridgehead = pb.bridgehead AND pd.type = 'LOCAL_APPROVAL');
