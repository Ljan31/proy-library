ALTER TABLE ediciones
ADD COLUMN isbn VARCHAR
(20);

ALTER TABLE ediciones
ADD CONSTRAINT uk_ediciones_isbn UNIQUE (isbn);