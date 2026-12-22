import Foundation
import Testing
@testable import WrData
import WrModels

/// The indentation of a step (`StoryStep.depth`): JSON of the sync API, the local database and
/// the import of the Compose database.
@Suite struct StepDepthTests {
    let directory = FileManager.default.temporaryDirectory
        .appending(path: "wr depth \(UUID().uuidString)", directoryHint: .isDirectory)

    private func decode(_ json: String) throws -> StoryStep {
        try JSONDecoder().decode(StoryStep.self, from: Data(json.utf8))
    }

    private func encode(_ step: StoryStep) throws -> [String: Any] {
        let data = try JSONEncoder().encode(step)
        return try #require(JSONSerialization.jsonObject(with: data) as? [String: Any])
    }

    // MARK: - JSON

    @Test func decodesTheDepthAndZeroWhenMissing() throws {
        #expect(try decode(#"{"id":"a","type":{"name":"message","number":0},"position":"0001000001","depth":2}"#).depth == 2)
        #expect(try decode(#"{"id":"a","type":{"name":"message","number":0},"position":"0001000001"}"#).depth == 0)
    }

    @Test func clampsTheDepthRead() throws {
        #expect(try decode(#"{"id":"a","type":{"name":"message","number":0},"position":"0001000001","depth":7}"#).depth == 2)
        #expect(try decode(#"{"id":"a","type":{"name":"message","number":0},"position":"0001000001","depth":-3}"#).depth == 0)
        // The title is never indented.
        #expect(try decode(#"{"id":"t","type":{"name":"title","number":11},"position":"0001000000","depth":1}"#).depth == 0)
        #expect(StoryStep(type: .text, position: Rank.first, depth: 9).depth == 2)
        #expect(StoryStep(type: .title, position: Rank.first, depth: 1).depth == 0)

        var step = StoryStep(type: .text, position: Rank.first)
        step.depth = 5
        #expect(step.depth == 2)
        step.depth = -1
        #expect(step.depth == 0)
    }

    @Test func leavesTheKeyOutAtZero() throws {
        let flat = try encode(StoryStep(id: "a", type: .text, text: "Hi", position: Rank.first))
        #expect(flat["depth"] == nil)
        // The rest is encoded like before: nil optionals left out, arrays always there.
        #expect(Set(flat.keys) == ["id", "type", "text", "steps", "tags", "spans", "position"])

        let indented = try encode(StoryStep(id: "a", type: .text, text: "Hi", position: Rank.first, depth: 1))
        #expect(indented["depth"] as? Int == 1)
    }

    @Test func roundTripsThroughJson() throws {
        let step = StoryStep(
            id: "a", type: .checkItem, text: "Hi", checked: true, position: Rank.at(3), parentId: "g",
            decoration: Decoration(backgroundColor: 4), lastUpdatedAt: 99, depth: 2
        )
        let decoded = try JSONDecoder().decode(StoryStep.self, from: JSONEncoder().encode(step))
        #expect(decoded == step)
    }

    @Test func aDepthChangeIsAContentChange() {
        let step = StoryStep(id: "a", type: .text, text: "Hi", position: Rank.first)
        var indented = step
        indented.depth = 1
        #expect(!step.hasSameContent(as: indented))
        #expect(step.hasSameContent(as: step))
    }

    // MARK: - Local database

    @Test func savesAndReadsTheDepth() async throws {
        let repository = LocalDocumentsRepository(directory: directory, seedsWelcome: false)
        var document = try await repository.createDocument(title: "Plan", parentId: Folder.rootId)
        document.content.append(StoryStep(id: "one", type: .text, text: "One", position: Rank.at(1), depth: 1))
        document.content.append(StoryStep(id: "two", type: .unorderedListItem, text: "Two", position: Rank.at(2), depth: 2))
        document.content.append(StoryStep(id: "three", type: .text, text: "Three", position: Rank.at(3)))
        try await repository.save(document)

        let loaded = try await repository.document(id: document.id)
        #expect(loaded.content.map(\.depth) == [0, 1, 2, 0])

        // A step edit writes the new depth too.
        var edited = loaded
        edited.content[1].depth = 0
        try repository.saveEdit(document: edited, changedSteps: [edited.content[1]], deletedStepIds: [])
        #expect(try await repository.document(id: document.id).content.map(\.depth) == [0, 0, 2, 0])

        let db = try SQLiteDatabase(url: directory.appending(path: "writeopia.sqlite"), journalMode: .wal)
        let stored = try db.query("SELECT id, depth FROM story_step WHERE document_id = ? ORDER BY position", [.text(document.id)]) { row in
            row.text(0).map { ($0, row.integer(1) ?? -1) }
        }
        #expect(stored.map(\.1) == [0, 0, 2, 0])
    }

    @Test func addsTheColumnToAnOlderDatabase() async throws {
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let url = directory.appending(path: "writeopia.sqlite")
        do {
            // The table as earlier versions made it, past the positions migration.
            let old = try SQLiteDatabase(url: url, journalMode: .wal)
            try old.execute(
                """
                CREATE TABLE meta (key TEXT PRIMARY KEY NOT NULL, value TEXT);
                INSERT INTO meta (key, value) VALUES ('positions_rank', '1');
                CREATE TABLE story_step (
                    id TEXT NOT NULL, document_id TEXT NOT NULL, position TEXT NOT NULL, last_updated_at INTEGER,
                    content TEXT NOT NULL, PRIMARY KEY (document_id, id)
                );
                INSERT INTO story_step VALUES ('s1', 'd1', '0001000001', 10,
                    '{"id":"s1","type":{"name":"message","number":0},"text":"Old","position":"0001000001"}');
                """
            )
        }

        let repository = LocalDocumentsRepository(directory: directory, seedsWelcome: false)
        let db = try SQLiteDatabase(url: url, journalMode: .wal)
        let columns = try db.query("PRAGMA table_info(story_step)") { $0.text(1) }
        #expect(columns.contains("depth"))
        #expect(try db.query("SELECT depth FROM story_step WHERE id = 's1'") { $0.integer(0) } == [0])

        try db.run(
            """
            INSERT INTO document (id, title, created_at, last_updated_at, workspace_id, parent_document_id)
            VALUES ('d1', 'Old', 1, 1, ?, 'root')
            """,
            [.text(repository.workspaceId)]
        )
        let loaded = try await repository.document(id: "d1")
        #expect(loaded.content.map(\.text) == ["Old"])
        #expect(loaded.content.map(\.depth) == [0])
    }

    // MARK: - Compose database

    @Test func importsTheDepthOfTheComposeApp() async throws {
        let composeUrl = directory.appending(path: "compose/writeopia_1.db")
        try FileManager.default.createDirectory(at: composeUrl.deletingLastPathComponent(), withIntermediateDirectories: true)
        let compose = try SQLiteDatabase(url: composeUrl, journalMode: .delete)
        try compose.execute(
            """
            CREATE TABLE documentEntity (id TEXT PRIMARY KEY, title TEXT NOT NULL, created_at INTEGER NOT NULL,
              last_updated_at INTEGER NOT NULL, workspace_id TEXT NOT NULL, favorite INTEGER NOT NULL, parent_document_id TEXT NOT NULL);
            CREATE TABLE storyStepEntity (id TEXT PRIMARY KEY, type INTEGER NOT NULL, text TEXT, checked INTEGER NOT NULL,
              position TEXT NOT NULL, document_id TEXT NOT NULL, tags TEXT NOT NULL, spans TEXT NOT NULL,
              depth INTEGER NOT NULL DEFAULT 0);
            INSERT INTO documentEntity VALUES ('d1', 'Plan', 1000, 2000, 'w', 0, 'root');
            INSERT INTO storyStepEntity VALUES ('t', 11, 'Plan', 0, '0001000000', 'd1', '', '', 0);
            INSERT INTO storyStepEntity VALUES ('a', 0, 'Flat', 0, '0001000001', 'd1', '', '', 0);
            INSERT INTO storyStepEntity VALUES ('b', 16, 'Inner', 0, '0001000002', 'd1', '', '', 2);
            INSERT INTO storyStepEntity VALUES ('c', 0, 'Too deep', 0, '0001000003', 'd1', '', '', 9);
            """
        )

        let repository = LocalDocumentsRepository(
            directory: directory.appending(path: "space", directoryHint: .isDirectory),
            composeDatabase: composeUrl
        )

        let document = try await repository.document(id: "d1")
        #expect(document.content.map(\.text) == ["Plan", "Flat", "Inner", "Too deep"])
        #expect(document.content.map(\.depth) == [0, 0, 2, 2])
    }
}
