package com.argon.luvionxt.data.innertube

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MusicVideoTypeDetectionTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun historyRow(videoId: String, title: String, musicVideoType: String): String = """
        {
          "musicResponsiveListItemRenderer": {
            "playlistItemData": { "videoId": "$videoId" },
            "thumbnail": {
              "musicThumbnailRenderer": {
                "thumbnail": {
                  "thumbnails": [{ "url": "https://lh3.googleusercontent.com/sq", "width": 226, "height": 226 }]
                }
              }
            },
            "overlay": {
              "musicItemThumbnailOverlayRenderer": {
                "content": {
                  "musicPlayButtonRenderer": {
                    "playNavigationEndpoint": {
                      "watchEndpoint": {
                        "videoId": "$videoId",
                        "watchEndpointMusicSupportedConfigs": {
                          "watchEndpointMusicConfig": { "musicVideoType": "$musicVideoType" }
                        }
                      }
                    }
                  }
                }
              }
            },
            "flexColumns": [
              {
                "musicResponsiveListItemFlexColumnRenderer": {
                  "text": { "runs": [{ "text": "$title" }] }
                }
              },
              {
                "musicResponsiveListItemFlexColumnRenderer": {
                  "text": { "runs": [{ "text": "TWICE" }] }
                }
              }
            ]
          }
        }
    """.trimIndent()

    @Test
    fun detectsOmvAndUgcVideosEvenWithSquareThumbnailsInHistoryRows() {
        val body = """
            { "items": [
              ${historyRow("I9nYSumuaLA", "Colbert Live Performance", "MUSIC_VIDEO_TYPE_UGC")},
              ${historyRow("bkQw-F1QTq4", "Official MV", "MUSIC_VIDEO_TYPE_OMV")},
              ${historyRow("m8CyyxWgNd8", "Alcohol-Free", "MUSIC_VIDEO_TYPE_ATV")}
            ] }
        """.trimIndent()
        val songs = InnertubeParser.collectSongsDeep(json.parseToJsonElement(body).jsonObject)
        assertEquals(3, songs.size)
        assertTrue(songs[0].isVideo, "UGC live performance with square thumb should be isVideo=true")
        assertTrue(songs[1].isVideo, "OMV music video with square thumb should be isVideo=true")
        assertFalse(songs[2].isVideo, "ATV catalogue track with square thumb should be isVideo=false")
    }

    @Test
    fun detectsVideosOnHomeTwoRowCardsEvenWithSquareThumbnails() {
        val body = """
            {
              "contents": {
                "singleColumnBrowseResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "content": {
                        "sectionListRenderer": {
                          "contents": [{
                            "musicCarouselShelfRenderer": {
                              "header": {
                                "musicCarouselShelfBasicHeaderRenderer": {
                                  "title": { "runs": [{ "text": "Listen again" }] }
                                }
                              },
                              "contents": [
                                {
                                  "musicTwoRowItemRenderer": {
                                    "title": { "runs": [{ "text": "Live Performance" }] },
                                    "subtitle": { "runs": [{ "text": "TWICE" }] },
                                    "thumbnailRenderer": {
                                      "musicThumbnailRenderer": {
                                        "thumbnail": {
                                          "thumbnails": [{ "url": "https://lh3.googleusercontent.com/sq", "width": 226, "height": 226 }]
                                        }
                                      }
                                    },
                                    "navigationEndpoint": {
                                      "watchEndpoint": {
                                        "videoId": "I9nYSumuaLA",
                                        "watchEndpointMusicSupportedConfigs": {
                                          "watchEndpointMusicConfig": { "musicVideoType": "MUSIC_VIDEO_TYPE_UGC" }
                                        }
                                      }
                                    }
                                  }
                                },
                                {
                                  "musicTwoRowItemRenderer": {
                                    "title": { "runs": [{ "text": "Alcohol-Free" }] },
                                    "subtitle": { "runs": [{ "text": "TWICE" }] },
                                    "thumbnailRenderer": {
                                      "musicThumbnailRenderer": {
                                        "thumbnail": {
                                          "thumbnails": [{ "url": "https://lh3.googleusercontent.com/sq", "width": 226, "height": 226 }]
                                        }
                                      }
                                    },
                                    "navigationEndpoint": {
                                      "watchEndpoint": {
                                        "videoId": "m8CyyxWgNd8",
                                        "watchEndpointMusicSupportedConfigs": {
                                          "watchEndpointMusicConfig": { "musicVideoType": "MUSIC_VIDEO_TYPE_ATV" }
                                        }
                                      }
                                    }
                                  }
                                }
                              ]
                            }
                          }]
                        }
                      }
                    }
                  }]
                }
              }
            }
        """.trimIndent()
        val shelves = InnertubeParser.parseHome(json.parseToJsonElement(body).jsonObject)
        assertEquals(1, shelves.size)
        val items = shelves[0].items
        assertEquals(2, items.size)
        assertTrue(items[0].isVideo, "UGC Home card with square thumb should be isVideo=true")
        assertFalse(items[1].isVideo, "ATV Home card with square thumb should be isVideo=false")
    }

    @Test
    fun detectsMpedNonCatalogueHomeCardsAsVideoEvenWithoutWatchEndpoint() {
        val body = """
            {
              "contents": {
                "singleColumnBrowseResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "content": {
                        "sectionListRenderer": {
                          "contents": [{
                            "musicCarouselShelfRenderer": {
                              "header": {
                                "musicCarouselShelfBasicHeaderRenderer": {
                                  "title": { "runs": [{ "text": "Listen again" }] }
                                }
                              },
                              "contents": [{
                                "musicTwoRowItemRenderer": {
                                  "title": { "runs": [{ "text": "SPECIAL LIVE" }] },
                                  "subtitle": { "runs": [{ "text": "TWICE" }] },
                                  "thumbnailRenderer": {
                                    "musicThumbnailRenderer": {
                                      "thumbnail": {
                                        "thumbnails": [{ "url": "https://lh3.googleusercontent.com/sq", "width": 226, "height": 226 }]
                                      }
                                    }
                                  },
                                  "navigationEndpoint": {
                                    "browseEndpoint": { "browseId": "MPEDMHbm4TvQGwg" }
                                  }
                                }
                              }]
                            }
                          }]
                        }
                      }
                    }
                  }]
                }
              }
            }
        """.trimIndent()
        val shelves = InnertubeParser.parseHome(json.parseToJsonElement(body).jsonObject)
        assertEquals(1, shelves.size)
        val item = shelves[0].items.single()
        assertEquals("MHbm4TvQGwg", item.videoId)
        assertTrue(item.isVideo, "MPED Home card should be isVideo=true even with square thumbnail")
    }
}
