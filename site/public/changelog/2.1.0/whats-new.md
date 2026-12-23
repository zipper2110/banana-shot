# BananaShot 2.1.0

## The detection finds more points

The detection now takes a second look at the gaps between the points it found. In our tests, the first result had more than 99 % of the points (98 % in 2.0.0).

The second look takes extra time. For a faster run, open **More options** in the Detect tab and turn off **Look for missed points**.

## It can use your graphics card

On a Windows PC with a separate graphics card, or on a Mac with Apple Silicon, the detection can now run on the graphics card. On our test laptop, an hour of video took about 30 minutes with the graphics card and about 50 minutes without it. If the graphics card doesn't work well, the app uses the processor.

## Who serves, and from which side

The detection now reads the server and the serve side in many more points. In one test match, it found the server in 149 of 150 points (98 in 2.0.0). When the serve doesn't fit the score, the review tells you where the mistake can be.

## Minor updates and fixes

- **More options** in the Detect tab: the time before and after each rally, **Look for missed points**, and **Use the GPU**. If you're new to the app, each point starts 0.5 s before the rally.
- The time on the **Start detection** button changes with your choices.
- The detection depends less on the sound of the video.
- After a detection that went badly, the app can ask you to tell the author about it. Nothing is sent until you click **Send**.
- Windows: if a file of the detection is missing, the app tells you which one and what to do.
