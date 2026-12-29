# BananaShot 2.1.0

## The detection finds more points

![More options in the Detect tab: the time before and after the rally, Look for missed points, and Use the GPU](options.png)

The detection now takes a second look at the gaps between the points it found. In our tests, it now finds about 99 % of the points. It shows some of them as possible points, and you decide.

The second look takes extra time. For a faster run with less precision, open **More options** in the Detect tab and turn off **Look for missed points**.

## It can use your graphics card

![A tennis ball above a glowing computer chip](gpu.png)

On both Windows and Mac, the detection can now run on the graphics card. In our tests, it took about 50 % less time. If the graphics card doesn't work well, the app uses the processor.

## Who serves, and from which side

The detection now reads the server and the serve side in many more points. In our tests, the server is now found in about 98 % of the points, up from about 65 % in 2.0.0. When the serve doesn't fit the score, the review tells you where the mistake can be.

## Each point as its own video

Want to finish the video in another editor? On the Export tab, select **Only points** or **Only favorites**, click the arrow next to **Start export**, and select **Export points as separate videos**. Each point becomes its own file, with the scoreboard and the comments if they are on.

## Different video files in one match

Our users asked for this one. The video files of one match can now have a different frame rate (for example 30 and 50 fps), different sound, or no sound. The export can use the highest frame rate of the files. If a file has a different picture size, rotation, or video format, the app tells you which one.

We don't have video files like these ourselves. If you have some, please try them and let us know how it works: open **More**, then **Contact**, and click **Send feedback**.

## Minor updates and fixes

- In Colors and Transform, the seek bar now shows only the trimmed part of the video, as in the Points tab.
- Export preview: you can make the window larger, it shows the number of the point that plays, and **Go to point** opens that point in the Points tab.
- Projects of other sports no longer have the Detect tab. We're sorry that it looked like the detection could work with other sports. It's only for tennis, and unfortunately we can't offer it for other sports at the moment.
- **More options** in the Detect tab: the time before and after each rally, **Look for missed points**, and **Use the GPU**. If you're new to the app, each point starts 0.5 s before the rally.
- The time on the **Start detection** button changes with your choices.
- If a detection goes badly, the app can ask you what went wrong. Nothing is sent until you click **Send**.
- Windows: if a file of the detection is missing, the app tells you which one and what to do.
- Review: the star and the A key mark a point as a favorite, as in the Points tab. When all points are reviewed, you can finish the review, and the possible points stay saved.
- Review: a winner click on a possible point now makes it a point with that winner. Before, the click went to the point before it.
- The time left of a detection is closer to the real time, and the progress bar doesn't go back.
- If you crop a video that you recorded with your phone upright, the crop now cuts the right part of the picture, in the preview and in the export.
- Videos with points that the detection found now have a small BananaShot watermark. It helps more people find the app. You can turn it off at any time, for free, in the **Scoreboard settings**.
