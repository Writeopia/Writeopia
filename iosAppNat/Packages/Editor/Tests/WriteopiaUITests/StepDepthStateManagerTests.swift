import Foundation
import Testing
@testable import WriteopiaUI
import Writeopia
import WrModels

/// Indentation (`StoryStep.depth`) in the editor: Tab, Shift+Tab, Backspace at the start and
/// Return.
@Suite struct StepDepthStateManagerTests {
    private func manager(_ steps: [StoryStep]) -> WriteopiaStateManager {
        let manager = WriteopiaStateManager()
        manager.loadDocument(WrDocument(id: "d", title: "Doc", workspaceId: "w", content: steps))
        return manager
    }

    private let title = StoryStep(id: "t", type: .title, text: "Doc", position: Rank.at(0))

    private func depths(_ manager: WriteopiaStateManager) -> [Int] {
        manager.currentStory.sortedStories.map(\.depth)
    }

    @Test func tabIndentsUpToTheDeepestLevelAndShiftTabComesBack() {
        let manager = manager([title, StoryStep(id: "a", type: .text, text: "One", position: Rank.at(1))])

        manager.changeDepth(by: 1, stepId: "a")
        #expect(depths(manager) == [0, 1])
        manager.changeDepth(by: 1, stepId: "a")
        manager.changeDepth(by: 1, stepId: "a")
        #expect(depths(manager) == [0, 2])

        manager.changeDepth(by: -1, stepId: "a")
        #expect(depths(manager) == [0, 1])
        manager.changeDepth(by: -1, stepId: "a")
        manager.changeDepth(by: -1, stepId: "a")
        #expect(depths(manager) == [0, 0])

        // The text and the position stay as they were.
        #expect(manager.currentStory.sortedStories.map(\.text) == ["Doc", "One"])
        #expect(manager.position(of: "a") == Rank.at(1))
    }

    @Test func theTitleIsNeverIndented() {
        let manager = manager([title, StoryStep(id: "a", type: .text, text: "One", position: Rank.at(1))])

        manager.changeDepth(by: 1, stepId: "t")

        #expect(depths(manager) == [0, 0])
        #expect(!manager.canUndo)
    }

    @Test func anyKindOfStepIsIndented() {
        let manager = manager([
            title,
            StoryStep(id: "c", type: .checkItem, text: "Task", checked: false, position: Rank.at(1)),
            StoryStep(id: "d", type: .divider, position: Rank.at(2)),
        ])

        manager.changeDepth(by: 1, stepId: "c")
        manager.changeDepth(by: 1, stepId: "d")

        #expect(depths(manager) == [0, 1, 1])
        #expect(manager.step(withId: "c")?.type.number == StoryType.checkItem.number)
    }

    @Test func tabIndentsTheSelectedLines() {
        let manager = manager([
            title,
            StoryStep(id: "a", type: .text, text: "One", position: Rank.at(1)),
            StoryStep(id: "b", type: .text, text: "Two", position: Rank.at(2)),
            StoryStep(id: "c", type: .text, text: "Three", position: Rank.at(3)),
        ])
        manager.onSelected(stepId: "a", isSelected: true)
        manager.onSelected(stepId: "b", isSelected: true)

        manager.changeDepth(by: 1, stepId: "a")

        #expect(depths(manager) == [0, 1, 1, 0])
    }

    @Test func aDepthChangeIsUndone() {
        let manager = manager([title, StoryStep(id: "a", type: .text, text: "One", position: Rank.at(1))])

        manager.changeDepth(by: 1, stepId: "a")
        #expect(manager.canUndo)
        manager.undo()
        #expect(depths(manager) == [0, 0])
        manager.redo()
        #expect(depths(manager) == [0, 1])
    }

    @Test func theDepthIsInTheContentToSave() {
        let manager = manager([title, StoryStep(id: "a", type: .text, text: "One", position: Rank.at(1))])
        let before = manager.documentContent

        manager.changeDepth(by: 1, stepId: "a")

        let after = manager.documentContent
        #expect(after.map(\.depth) == [0, 1])
        #expect(!before[1].hasSameContent(as: after[1]))
    }

    @Test func backspaceAtTheStartOfAnIndentedStepOutdentsIt() throws {
        let manager = manager([
            title,
            StoryStep(id: "a", type: .text, text: "One", position: Rank.at(1)),
            StoryStep(id: "b", type: .unorderedListItem, text: "Two", position: Rank.at(2), depth: 2),
        ])

        manager.onErase(stepId: "b")
        // One level to the left; still a list item, not merged.
        #expect(depths(manager) == [0, 0, 1])
        #expect(manager.step(withId: "b")?.type.number == StoryType.unorderedListItem.number)
        #expect(manager.currentStory.sortedStories.map(\.text) == ["Doc", "One", "Two"])
        let request = try #require(manager.focusRequest)
        #expect(request.stepId == "b")
        #expect(request.cursor == 0)

        manager.onErase(stepId: "b")
        #expect(depths(manager) == [0, 0, 0])
        #expect(manager.step(withId: "b")?.type.number == StoryType.unorderedListItem.number)

        // At depth 0, Backspace does what it did before: the list item becomes a paragraph.
        manager.onErase(stepId: "b")
        #expect(manager.step(withId: "b")?.type.number == StoryType.text.number)

        manager.undo()
        manager.undo()
        #expect(depths(manager) == [0, 0, 1])
    }

    @Test func returnKeepsTheDepthOfTheSplitStep() {
        let manager = manager([
            title,
            StoryStep(id: "a", type: .unorderedListItem, text: "OneTwo", position: Rank.at(1), depth: 1),
            StoryStep(id: "b", type: .text, text: "After", position: Rank.at(2)),
        ])

        manager.handleTextInput("One\nTwo\nThree", cursor: 4, stepId: "a")

        let stories = manager.currentStory.sortedStories
        #expect(stories.map { $0.text ?? "" } == ["Doc", "One", "Two", "Three", "After"])
        #expect(stories.map(\.depth) == [0, 1, 1, 1, 0])
    }

    @Test func aLockedDocumentIsNotIndented() {
        let manager = manager([title, StoryStep(id: "a", type: .text, text: "One", position: Rank.at(1))])
        manager.isEditable = false

        manager.changeDepth(by: 1, stepId: "a")

        #expect(depths(manager) == [0, 0])
    }

    @Test func theMenuButtonsActOnTheLineWithTheCursor() {
        let manager = manager([title, StoryStep(id: "a", type: .text, text: "One", position: Rank.at(1))])
        manager.onFocusChange(stepId: "a", hasFocus: true)

        #expect(!manager.canChangeDepthOfBlocks(by: -1))
        #expect(manager.canChangeDepthOfBlocks(by: 1))
        manager.changeDepthOfBlocks(by: 1)
        manager.changeDepthOfBlocks(by: 1)
        #expect(depths(manager) == [0, 2])
        #expect(!manager.canChangeDepthOfBlocks(by: 1))
        #expect(manager.canChangeDepthOfBlocks(by: -1))
    }

    @Test func theDepthIsDrawn() {
        let manager = manager([title, StoryStep(id: "a", type: .text, text: "One", position: Rank.at(1), depth: 2)])

        let drawn = manager.toDraw.first { $0.id == "a" }
        #expect(drawn?.storyStep.depth == 2)
        #expect(EditorLayout.indent(of: drawn!.storyStep) == 48)
    }
}
