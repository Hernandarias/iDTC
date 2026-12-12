INSERT INTO users (
  email, password, first_name, last_name, institution, status,
  preferred_locale, must_change_password, created_at, updated_at,
  document, role_id
) SELECT
  'admin@idtc.edu.uy',
  '$2a$10$Oc7OdZhqmffJs7O2o/FgRuRIT0d.p04ky0ykkt9ngxgWj3uzm9vp.',
  'Admin',
  'iDTC',
  'iDTC',
  'ACTIVE',
  'es-UY',
  FALSE,
  CURRENT_TIMESTAMP,
  CURRENT_TIMESTAMP,
  '00000000',
  r.id
FROM roles r WHERE r.name = 'ADMIN'
  AND 1 = 0
  AND NOT EXISTS (
    SELECT 1 FROM users u
    WHERE u.email = 'admin@idtc.edu.uy'
  );

INSERT INTO users (
  email, password, first_name, last_name, institution, status,
  preferred_locale, must_change_password, created_at, updated_at,
  document, role_id
) SELECT
  'docente@idtc.edu.uy',
  '$2a$10$iSKIIRiPY0RWl6hysgLc1u2KGz0fg0bQRRvkHwAcGWEebYWuXIGCu',
  'Docente',
  'Prueba',
  'iDTC',
  'ACTIVE',
  'es-UY',
  FALSE,
  CURRENT_TIMESTAMP,
  CURRENT_TIMESTAMP,
  'DOCENTE-001',
  r.id
FROM roles r WHERE r.name = 'TEACHER'
  AND 1 = 0
  AND NOT EXISTS (
    SELECT 1 FROM users u
    WHERE u.email = 'docente@idtc.edu.uy'
  );
