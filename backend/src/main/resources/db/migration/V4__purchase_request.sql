CREATE TABLE purchasing_member (
    login text PRIMARY KEY,
    organization text NOT NULL CHECK (btrim(organization) <> ''),
    can_approve boolean NOT NULL
);

INSERT INTO purchasing_member(login, organization, can_approve) VALUES
    ('purchasing', 'EAST', false),
    ('service-account-verify-purchasing', 'EAST', false);

CREATE SEQUENCE purchase_number;
CREATE TABLE purchase_request (
    number text PRIMARY KEY DEFAULT ('PO-' || nextval('purchase_number')),
    applicant text NOT NULL REFERENCES purchasing_member(login),
    organization text NOT NULL,
    request_key uuid NOT NULL,
    sku varchar(32) NOT NULL REFERENCES product(sku),
    quantity integer NOT NULL CHECK (quantity > 0),
    state text NOT NULL DEFAULT 'PENDING' CHECK (state IN ('PENDING','APPROVED')),
    submitted_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (applicant, request_key)
);
ALTER SEQUENCE purchase_number OWNED BY purchase_request.number;

CREATE TABLE purchase_event (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    number text NOT NULL REFERENCES purchase_request(number),
    sku varchar(32) NOT NULL,
    actor text NOT NULL,
    organization text NOT NULL,
    occurred_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    previous_state text,
    current_state text NOT NULL,
    CHECK ((previous_state IS NULL AND current_state = 'PENDING')
        OR (previous_state IS NOT NULL AND previous_state = 'PENDING' AND current_state = 'APPROVED')),
    UNIQUE (number, current_state)
);
