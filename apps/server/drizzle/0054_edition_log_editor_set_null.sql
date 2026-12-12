ALTER TABLE "edition_log" DROP CONSTRAINT "edition_log_editor_id_editor_id_fk";
--> statement-breakpoint
ALTER TABLE "edition_log" ADD CONSTRAINT "edition_log_editor_id_editor_id_fk" FOREIGN KEY ("editor_id") REFERENCES "public"."editor"("id") ON DELETE set null ON UPDATE no action;