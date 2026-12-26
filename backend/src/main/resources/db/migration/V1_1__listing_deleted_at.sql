-- A listing its landlord deletes stays in the database: past stays, chats and reports point at it.
ALTER TABLE `rooms` ADD COLUMN `deleted_at` datetime(6) DEFAULT NULL;
