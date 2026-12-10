// Слои адаптивной иконки Android (432×432): фон-доска и конь.
// Запуск: swift icon/make_android_icon.swift <папка>
import AppKit

let dir = CommandLine.arguments.count > 1 ? CommandLine.arguments[1] : "."
let size: CGFloat = 432

func render(_ name: String, _ body: (CGContext) -> Void) {
    let rep = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: Int(size), pixelsHigh: Int(size),
                               bitsPerSample: 8, samplesPerPixel: 4, hasAlpha: true, isPlanar: false,
                               colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0)!
    NSGraphicsContext.saveGraphicsState()
    NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: rep)
    body(NSGraphicsContext.current!.cgContext)
    NSGraphicsContext.restoreGraphicsState()
    try! rep.representation(using: .png, properties: [:])!.write(to: URL(fileURLWithPath: "\(dir)/\(name)"))
}

// Фон: доска 4×4 с затемнением к краям (как у иконки для Mac)
render("ic_launcher_background.png") { _ in
    let light = NSColor(red: 0.93, green: 0.84, blue: 0.68, alpha: 1)
    let dark = NSColor(red: 0.69, green: 0.50, blue: 0.35, alpha: 1)
    let cell = size / 4
    for r in 0..<4 { for c in 0..<4 {
        ((r + c) % 2 == 0 ? dark : light).setFill()
        NSRect(x: CGFloat(c) * cell, y: CGFloat(r) * cell, width: cell, height: cell).fill()
    }}
    let full = NSBezierPath(rect: NSRect(x: 0, y: 0, width: size, height: size))
    NSGradient(colors: [NSColor.black.withAlphaComponent(0), NSColor.black.withAlphaComponent(0.4)])!
        .draw(in: full, relativeCenterPosition: NSPoint(x: 0, y: 0.15))
}

// Передний план: белый конь в безопасной зоне (центральные ~2/3)
render("ic_launcher_foreground.png") { ctx in
    let font = NSFont(name: "Apple Symbols", size: 240)!
    let s = NSAttributedString(string: "♞\u{FE0E}", attributes: [
        .font: font, .foregroundColor: NSColor.white,
        .strokeColor: NSColor(white: 0.12, alpha: 1), .strokeWidth: -2.5])
    let line = CTLineCreateWithAttributedString(s)
    let b = CTLineGetImageBounds(line, ctx)
    ctx.setShadow(offset: CGSize(width: 0, height: -8), blur: 14, color: NSColor.black.withAlphaComponent(0.6).cgColor)
    ctx.textPosition = CGPoint(x: (size - b.width) / 2 - b.minX, y: (size - b.height) / 2 - b.minY)
    CTLineDraw(line, ctx)
}
print("Иконка Android: \(dir)")
