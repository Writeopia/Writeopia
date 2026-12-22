import Foundation
import WrModels

/// Which published presentations a folder shows, like `presentationsByFolder` of the Compose
/// `NotesUseCase`: the ones in the folder, and at the top level also the ones whose folder is
/// gone, so they can't get lost.
enum FolderPresentations {
    static func of(
        folderId: String,
        in all: [WebPresentation],
        folderExists: (String) async -> Bool
    ) async -> [WebPresentation] {
        var shown: [WebPresentation] = []
        for presentation in all {
            if presentation.folderId == folderId {
                shown.append(presentation)
            } else if folderId == WebPresentation.rootFolder, !(await folderExists(presentation.folderId)) {
                shown.append(presentation)
            }
        }
        return shown
    }
}
