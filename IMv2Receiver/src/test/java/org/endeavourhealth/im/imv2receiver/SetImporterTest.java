package org.endeavourhealth.im.imv2receiver;

import com.amazonaws.services.s3.AmazonS3;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

/**
 * The original test, with io.findify:s3mock (port 8001) replaced by {@link S3Stub} on a free port.
 * The two original test methods are unchanged; downloadFile is new.
 */
public class SetImporterTest {

    private SetImporter setImporter;
    private AmazonS3 s3;
    private S3Stub api;


    @Before
    public void setup() throws Exception {

        this.setImporter = new SetImporter();

        api = new S3Stub();

        /* AWS S3 client setup.
         *  withPathStyleAccessEnabled(true) trick is required to overcome S3 default
         *  DNS-based bucket access scheme
         *  resulting in attempts to connect to addresses like "bucketname.localhost"
         *  which requires specific DNS setup.
         */
        s3 = api.client();

        s3.createBucket("testbucket");
        s3.putObject("testbucket", "2022.02.25.11:45:00_valueset.tsv", "http://endhealth.info/im#VSET_371\tConcept set - Referral\t12573\n" +
                "http://endhealth.info/im#CSET_Covid0\tCovid related value sets\t76895");
    }

    @Test
    public void sortFilenames(){
        List<String> filenames = Arrays.asList("2021.02.10.10:15:20_", "2021.02.10.10:20:20_","2021.03.05.08:30:00_", "2021.02.10.10:05:20_");
        setImporter.sortFileNames(filenames);
        System.out.println(filenames);
        Assert.assertEquals(filenames, Arrays.asList("2021.02.10.10:05:20_", "2021.02.10.10:15:20_", "2021.02.10.10:20:20_","2021.03.05.08:30:00_"));
    }

    @Test
    public void listObjects() {
        String actual = setImporter.listObjects("testbucket", s3).getObjectSummaries().get(0).getKey();
        String filename = "2022.02.25.11:45:00_valueset.tsv";
        System.out.println(actual);
        Assert.assertEquals(filename,actual);
    }

    @Test
    public void downloadFile() throws Exception {
        byte[] body = setImporter.DownloadFile("testbucket", s3, "2022.02.25.11:45:00_valueset.tsv").readAllBytes();
        Assert.assertTrue(new String(body, StandardCharsets.UTF_8).startsWith("http://endhealth.info/im#VSET_371\t"));
    }

    @After
    public void closeDown() {
        s3.shutdown();
        api.close();
    }


}
