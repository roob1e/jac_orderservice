--liquibase formatted sql
--changeset orders:004-order-line-prices
ALTER TABLE order_items ADD COLUMN unit_price NUMERIC(19,2);
UPDATE order_items oi SET unit_price = i.price FROM items i WHERE oi.item_id = i.id;
ALTER TABLE order_items ALTER COLUMN unit_price SET NOT NULL;
CREATE INDEX idx_order_items_order_id ON order_items(order_id);
