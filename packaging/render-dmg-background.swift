import AppKit

guard CommandLine.arguments.count == 2,
      let bitmap = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: 900, pixelsHigh: 560,
                                    bitsPerSample: 8, samplesPerPixel: 4, hasAlpha: true,
                                    isPlanar: false, colorSpaceName: .deviceRGB,
                                    bytesPerRow: 0, bitsPerPixel: 0),
      let context = NSGraphicsContext(bitmapImageRep: bitmap) else { fatalError("Cannot create image") }
NSGraphicsContext.saveGraphicsState()
NSGraphicsContext.current = context
NSColor.white.setFill()
NSRect(x: 0, y: 0, width: 900, height: 560).fill()
let paragraph = NSMutableParagraphStyle()
paragraph.alignment = .center
let heading: [NSAttributedString.Key: Any] = [.font: NSFont.boldSystemFont(ofSize: 36), .foregroundColor: NSColor(calibratedRed: 23/255, green: 23/255, blue: 27/255, alpha: 1), .paragraphStyle: paragraph]
let subtitle: [NSAttributedString.Key: Any] = [.font: NSFont.systemFont(ofSize: 22), .foregroundColor: NSColor(calibratedRed: 110/255, green: 112/255, blue: 121/255, alpha: 1), .paragraphStyle: paragraph]
("Install Droidover" as NSString).draw(in: NSRect(x: 0, y: 404, width: 900, height: 50), withAttributes: heading)
("Drag Droidover to Applications" as NSString).draw(in: NSRect(x: 0, y: 364, width: 900, height: 32), withAttributes: subtitle)
NSColor(calibratedRed: 139/255, green: 143/255, blue: 153/255, alpha: 1).setStroke()
let arrow = NSBezierPath()
arrow.lineWidth = 5
arrow.lineCapStyle = .round
arrow.lineJoinStyle = .round
arrow.move(to: NSPoint(x: 370, y: 210))
arrow.line(to: NSPoint(x: 530, y: 210))
arrow.move(to: NSPoint(x: 508, y: 232))
arrow.line(to: NSPoint(x: 535, y: 210))
arrow.line(to: NSPoint(x: 508, y: 188))
arrow.stroke()
NSGraphicsContext.restoreGraphicsState()
guard let png = bitmap.representation(using: .png, properties: [:]) else { fatalError("Cannot encode image") }
try png.write(to: URL(fileURLWithPath: CommandLine.arguments[1]))
